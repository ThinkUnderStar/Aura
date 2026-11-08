"""
RAG 检索流程：多查询召回 → 阈值过滤 → 精排 → 邻近块合并 → 截断。

相比最初版本（MultiQuery → ContextualCompression[rerank + LLMChainExtractor]）的改动与原因：

1. **阈值改成拿原始余弦比较**：原实现用 langchain 的 similarity_score_threshold，
   它会依据 collection 的索引推断相关性换算函数；拿不到 index_params 时默认套 L2 的
   换算（1 - d/4.0），而 Milvus 在 COSINE 下返回的本身就是余弦（越高越相关），
   二次换算后阈值彻底失效（详见 CosineTopKRetriever 的注释）。
2. **删掉 LLMChainExtractor**：它会对每条命中块各调一次小模型做抽取，一次问答平白多
   5 次串行调用，延迟翻几倍；3B 模型抽关键句还极易漏句或改写，抽掉的常常正是答案句。
   压缩改由「精排 + 邻近块合并」完成，纯规则、零额外模型调用。
3. **召回/精排/末段分层**：召回池 40 → 精排 10 → 送 LLM 6。原来是「20 条直接砍到 5 条」，
   rerank 一旦判错就毫无挽回余地。
4. **兜底相似查询**：阈值把候选全部筛掉时，退回纯相似度取最相近的若干切片，
   保证「问了就一定有东西可答」，而不是空手而归。
5. **邻近块合并**：同一文档、同一章节里 chunk_index 相邻的块拼回去，补全被切块切断的上下文。
6. **metadata 反序列化**：Milvus 里 metadata 是 JSON 字符串，展平后才能用于合并与溯源。
"""
import json
import logging
import re
from typing import Any, Dict, List, Optional, Tuple

from langchain_classic.retrievers import MultiQueryRetriever
from langchain_classic.retrievers.document_compressors import CrossEncoderReranker
from langchain_core.callbacks import CallbackManagerForRetrieverRun
from langchain_core.documents import Document
from langchain_core.retrievers import BaseRetriever
from langchain_milvus import Milvus

from app.core.config import settings
from app.core.llm import embedding_llm, multi_query_llm, reranker_llm
from app.db.milvus.client import milvus_client

logger = logging.getLogger(__name__)

# 全局只加载一次：Reranker 压缩器（交叉编码器精排，按相关性重新打分）
reranker = CrossEncoderReranker(
    model=reranker_llm,
    top_n=settings.RERANK_TOP_N,
)

# 块正文前缀形如「【文档名 > 章节】」，合并相邻块时要先剥掉，否则拼接后中间夹一堆前缀
_PREFIX_PATTERN = re.compile(r"^【[^\n]*】\n?")


def _strip_prefix(text: str) -> str:
    return _PREFIX_PATTERN.sub("", text, count=1)


class CosineTopKRetriever(BaseRetriever):
    """
    按「原始余弦相似度」取 Top-K 并过滤的检索器。

    为什么不用 langchain 自带的 similarity_score_threshold：
    它会在比较阈值前先过一道 relevance_score_fn。而该函数靠 collection 的 index_params
    判断度量类型——没传 index_params 时 langchain_milvus 会告警并默认按 L2 处理，
    套用 `1 - d / 4.0`。Milvus 在 COSINE 度量下返回的**本身就是余弦相似度**
    （越高越相关，值域 [-1, 1]），再套一次 L2 换算就出两个问题：

        1) 值域被平移：cos∈[-1,1] → 换算后∈[0.75,1.25]，
           于是任何小于 0.75 的阈值都恒为真，过滤等于没写；
        2) 方向被反转：cosine 越大，换算值越小。
           原始余弦 0.286（完全不相关） → 换算后 0.9285
           原始余弦 0.630（精准命中）   → 换算后 0.8425
           想把阈值调高来「收紧」，反而会把正确答案筛掉、把噪声留下。

    这里直接拿 Milvus 返回的原始分数与阈值比较，语义清晰、可预期，
    RETRIEVE_SCORE_THRESHOLD 的单位就是余弦值本身。
    """

    store: Any
    k: int = 40
    threshold: float = 0.40

    def _keep(self, pairs) -> List[Document]:
        """只保留余弦不低于阈值的块；顺序沿用 Milvus 的相似度降序。"""
        return [doc for doc, score in pairs if score >= self.threshold]

    def _get_relevant_documents(
        self, query: str, *, run_manager: Optional[CallbackManagerForRetrieverRun] = None
    ) -> List[Document]:
        return self._keep(self.store.similarity_search_with_score(query, k=self.k))

    async def _aget_relevant_documents(
        self, query: str, *, run_manager: Optional[CallbackManagerForRetrieverRun] = None
    ) -> List[Document]:
        # 多查询变体是并发发出的（MultiQueryRetriever 内部 asyncio.gather），
        # 这里直接用 Milvus 的异步接口，避免退回线程池占线程
        pairs = await self.store.asimilarity_search_with_score(query, k=self.k)
        return self._keep(pairs)


def _normalize_metadata(docs: List[Document]) -> List[Document]:
    """
    把 Milvus 返回的 metadata 字符串展开成扁平字段。

    collection 里 metadata 是 VARCHAR（存的是 JSON 字符串），检索回来会挂在
    doc.metadata["metadata"] 下。展开后 chunk_index / page / heading_path
    才能用于邻近合并，也让最终喂给 LLM 的文本更干净。
    """
    for doc in docs:
        raw = doc.metadata.get("metadata")
        if isinstance(raw, str):
            try:
                inner = json.loads(raw)
            except (ValueError, TypeError):
                continue
            if isinstance(inner, dict):
                doc.metadata.pop("metadata", None)
                for key, value in inner.items():
                    doc.metadata.setdefault(key, value)
    return docs


def _concat_with_overlap(head: str, tail: str, max_overlap: int = 200) -> str:
    """
    拼接两块时消掉切块 overlap 造成的重复部分（从最长可能重叠往下试）。

    下限取 4 个字符：太少（如单个句号）容易把恰好同尾的无关内容误判成重叠。
    注意上界要跟着实际长度走——块比 max_overlap 还短时，从「min(长度)」开始试才有意义。
    """
    limit = min(len(head), len(tail), max_overlap)
    for size in range(limit, 3, -1):
        if head.endswith(tail[:size]):
            return head + tail[size:]
    return head + "\n" + tail


def _merge_neighbors(docs: List[Document], max_chars: int) -> List[Document]:
    """
    合并同一文档、同一章节中相邻（chunk_index 相差不超过 1）的块。

    精排返回的往往是零散的块，完整上下文常在被切开的邻居里；把邻居拼回来能让 LLM
    看到整段话，而不是半句。拼接后按各组在原结果中的最好名次重排，保证相关性顺序不被打乱。
    """
    order = {id(doc): i for i, doc in enumerate(docs)}
    groups: Dict[Tuple[str, str, str], List[Document]] = {}
    for doc in docs:
        name = str(doc.metadata.get("document_name") or "")
        heading = str(doc.metadata.get("heading_path") or "")
        index = doc.metadata.get("chunk_index")
        # 老版本切块入库的块没有 chunk_index。此时若按默认值 0 参与比较，
        # 同文档的所有块都会「看起来相邻」而被误拼成一大段，所以让它们各自成组。
        suffix = "" if isinstance(index, int) else f"#{id(doc)}"
        groups.setdefault((name, heading, suffix), []).append(doc)

    merged: List[Document] = []
    for _, group in groups.items():
        group.sort(key=lambda d: (d.metadata.get("chunk_index", 0), order[id(d)]))
        current = group[0]
        first_rank = order[id(current)]
        last_index = current.metadata.get("chunk_index", 0)

        for doc in group[1:]:
            index = doc.metadata.get("chunk_index", 0)
            body = _strip_prefix(doc.page_content)
            if index - last_index <= 1 and len(current.page_content) + len(body) <= max_chars:
                current.page_content = _concat_with_overlap(
                    current.page_content.rstrip(), body.strip()
                )
                last_index = index
            else:
                current.metadata["_rank"] = first_rank
                merged.append(current)
                current, first_rank, last_index = doc, order[id(doc)], index

        current.metadata["_rank"] = first_rank
        merged.append(current)

    merged.sort(key=lambda d: d.metadata.pop("_rank", 0))
    return merged


async def _fallback_similarity(question: str, vector_store: Milvus) -> List[Document]:
    """
    兜底：阈值把候选全部筛掉时，退回纯相似度检索，取最相近的若干切片。

    注意这里**不再应用阈值**——兜底的意义就是"宁可给最接近的，也不空手"，
    此时答案质量由精排和最终条数上限把关。
    """
    logger.info(
        "阈值过滤后无候选，兜底为纯相似度检索 k=%d", settings.RETRIEVE_FALLBACK_TOP_K
    )
    retriever = vector_store.as_retriever(
        search_type="similarity",
        search_kwargs={"k": settings.RETRIEVE_FALLBACK_TOP_K},
    )
    return await retriever.ainvoke(question)


async def _search(question: str, collection_name: str) -> List[Document]:
    """检索主体（集合的 load / release 生命周期由 rag_ask 负责）。"""
    vector_store = Milvus(
        collection_name=collection_name,
        embedding_function=embedding_llm,
        connection_args={
            "uri": settings.MILVUS_URI,
            "token": settings.MILVUS_TOKEN,
            "db_name": settings.MILVUS_DB_NAME,
        },
        text_field="text",
        vector_field="vector",
    )

    retriever = CosineTopKRetriever(
        store=vector_store,
        k=settings.RETRIEVE_TOP_K,
        threshold=settings.RETRIEVE_SCORE_THRESHOLD,
    )

    # 查询解构：一个自然语言问题展开成多个检索视角，提升同义表述的召回
    try:
        multi_query_retriever = MultiQueryRetriever.from_llm(
            retriever=retriever, llm=multi_query_llm
        )
        candidates = await multi_query_retriever.ainvoke(question)
    except Exception as e:  # noqa: BLE001 变体生成属可选增强，失败必须降级而非让整条检索挂掉
        logger.warning("多查询扩展失败，降级为单查询检索：%s: %s", type(e).__name__, e)
        candidates = await retriever.ainvoke(question)

    if not candidates and settings.RETRIEVE_FALLBACK_ON_EMPTY:
        candidates = await _fallback_similarity(question, vector_store)

    candidates = _normalize_metadata(candidates)
    logger.info("召回候选 %d 条 collection=%s", len(candidates), collection_name)
    if not candidates:
        return []

    # 精排：交叉编码器逐条重打分，只保留 top_n（默认 10）
    compressed = await reranker.acompress_documents(candidates, question)

    # 邻近合并：把同章节相邻块拼回去（上限设为 3 倍块长，避免拼成一大坨稀释相关性）
    if settings.NEIGHBOR_MERGE:
        compressed = _merge_neighbors(compressed, max_chars=settings.SPLIT_CHUNK_SIZE * 3)

    return compressed[: settings.FINAL_TOP_K]


async def rag_ask(question: str, collection_name: str) -> List[Document]:
    """
    单个知识库的 RAG 检索：多查询召回 → 阈值过滤 → 精排 → 邻近合并 → 截断。

    :param question: 用户问的问题
    :param collection_name: milvus collection name
    :return: 从知识库查询的结果（最多 FINAL_TOP_K 条）
    """
    logger.info("rag_ask 开始 collection=%s question=%r", collection_name, question)

    await milvus_client.load_collection(collection_name)

    # release 必须放在 finally：集合长期 loaded 会拖慢甚至阻塞后续的 drop_collection，
    # 而删除知识库时调用方正持着数据库行锁等这个返回，一旦卡住会连锁成「删不掉、恢复不了」
    try:
        result = await _search(question, collection_name)
        logger.info("rag_ask 返回 %d 条 collection=%s", len(result), collection_name)
        return result
    finally:
        try:
            await milvus_client.release_collection(collection_name)
        except Exception as e:  # noqa: BLE001 释放失败不应覆盖真正的检索异常
            logger.warning("release_collection 失败 collection=%s: %s", collection_name, e)
