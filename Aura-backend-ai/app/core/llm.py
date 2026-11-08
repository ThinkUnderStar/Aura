from langchain_community.cross_encoders import HuggingFaceCrossEncoder
from langchain_ollama import ChatOllama, OllamaEmbeddings
from langchain_openai import ChatOpenAI

from app.core.config import settings

#=======================RAG 相关模型===========================
#创建嵌入模型
embedding_llm = OllamaEmbeddings(model=settings.EMBEDDING_MODEL)

#初始化一个本地 LLM (用于生成查询变体)
multi_query_llm = ChatOllama(
    model=settings.MULTI_QUERY_MODEL,
    temperature=0.4
)

#创建对话历史压缩模型（仅用于长对话摘要，不参与 RAG 检索）
summary_llm = ChatOllama(
    model=settings.SUMMARY_MODEL,
    temperature=0.1
)

#创建精排序模型
# 设备由 RERANKER_DEVICE 控制：8GB 显存下 reranker 与 Ollama 嵌入模型同时驻留 GPU 会 OOM，
# 默认放 CPU（精排只处理 10 条候选，CPU 也就 1~2 秒），显存充裕时再改 cuda
reranker_llm = HuggingFaceCrossEncoder(
    model_name=settings.RERANKER_MODEL,
    model_kwargs={"device": settings.RERANKER_DEVICE}
)

#=========================用户交互 LLM===============================
chat_llm = ChatOpenAI(
    model=settings.CHAT_MODEL_NAME,
    temperature=settings.CHAT_MODEL_TEMPERATURE,
    base_url=settings.CHAT_MODEL_BASE_URL,
    api_key=settings.CHAT_MODEL_API_KEY,
    extra_body={
        "thinking": {"type": "disabled"}  #考虑到兼容问题，关闭深度思考
    }
)