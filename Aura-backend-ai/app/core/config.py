from urllib.parse import quote_plus

from pydantic_settings import BaseSettings, SettingsConfigDict

class Settings(BaseSettings):
    """应用配置类，自动从 .env 文件和环境变量加载配置"""

    # ==================== 服务基础配置 ====================
    APP_NAME: str = "Aura AI Service"
    APP_VERSION: str = "1.0.0"
    DEBUG: bool = True
    HOST: str = "0.0.0.0"
    PORT: int = 8002

    # ==================== MySQL 数据库配置 ====================
    MYSQL_HOST: str = "localhost"
    MYSQL_PORT: int = 3306
    MYSQL_USER: str = "root"
    MYSQL_PASSWORD: str = ""
    MYSQL_DATABASE: str = "aura"

    @property
    def MYSQL_URL(self) -> str:
        encoded_pwd = quote_plus(self.MYSQL_PASSWORD)
        return (
            f"mysql+asyncmy://{self.MYSQL_USER}:{encoded_pwd}"
            f"@{self.MYSQL_HOST}:{self.MYSQL_PORT}/{self.MYSQL_DATABASE}?charset=utf8mb4"
        )

    # ==================== Milvus 配置 ====================
    MILVUS_URI: str = "http://localhost:19530"
    MILVUS_TOKEN: str = "root:Milvus"  # 本地默认认证
    MILVUS_DB_NAME: str = "aura"  # 默认数据库
    MILVUS_DIMENSION: int = 2560  # 默认向量维度

    # ==================== PostgreSql 配置 ====================
    POSTGRES_URL: str = "postgresql://postgres:密码@localhost:5432/aura"

    # ==================== RAG 配置 ====================
    DOCUMENT_ROOT: str = "../Aura-backend-server/docs"
    SPLIT_CHUNK_SIZE: int = 512  # 每块最大字符数
    SPLIT_CHUNK_OVERLAP: int = 64  # 相邻两块重叠字符数
    EMBEDDING_MODEL: str = "qwen3-embedding:4b" #嵌入式模型
    MULTI_QUERY_MODEL: str = "qwen2.5:3b" #多重查询模型（必须用中文模型，否则中文查询变体质量差）
    RERANKER_MODEL: str = "BAAI/bge-reranker-v2-m3" #精排序模型
    RERANKER_DEVICE: str = "cpu"  # 精排推理设备：8GB 显存下与 Ollama 嵌入模型同时上 GPU 会 OOM，默认 CPU；显存充裕可改 cuda
    SUMMARY_MODEL: str = "qwen2.5:3b" #对话历史压缩模型（RAG 已不再使用抽取模型，此模型只服务长对话摘要）

    # ---- 检索分层参数：召回放宽、精排收紧、末段截断 ----
    RETRIEVE_TOP_K: int = 40              # 单个查询变体的向量召回条数
    RETRIEVE_SCORE_THRESHOLD: float = 0.40  # 原始余弦下限（实测分界：相关题 0.50+、无关题 ≤0.35）
    RERANK_TOP_N: int = 10                # 精排后保留条数
    FINAL_TOP_K: int = 6                  # 最终送给 LLM 的条数（含邻近合并）
    NEIGHBOR_MERGE: bool = True           # 同文档同章节的相邻块自动拼接

    # ---- 兜底：阈值把候选全筛掉时，退回纯相似度取最相近的切片 ----
    RETRIEVE_FALLBACK_ON_EMPTY: bool = True
    RETRIEVE_FALLBACK_TOP_K: int = 10     # 兜底相似度检索的条数

    #====================用户交互 LLM========================
    CHAT_MODEL_NAME: str #OpenAI系列的模型名
    CHAT_MODEL_API_KEY: str #对应模型的API密钥
    CHAT_MODEL_BASE_URL: str #对应模型的API地址
    CHAT_MODEL_TEMPERATURE: float #模型对应的随机性控制参数

    # ==================== ComfyUI 配置 ====================
    COMFYUI_HOST: str = "http://localhost:8188"
    COMFYUI_WORKFLOW: str = "workflow.json"
    COMFYUI_SAVE_PATH: str ="../Aura-backend-server/docs/temp_images"

    # ==================== tavily 配置 ======================
    TAVILY_API_KEY: str

    # ==================== Pydantic 配置加载规则 ====================
    model_config = SettingsConfigDict(
        env_file=".env",
        env_file_encoding="utf-8",
        case_sensitive=True,
        extra="ignore"
    )

# 创建全局配置单例
settings = Settings()