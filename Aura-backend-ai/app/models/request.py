from datetime import datetime
from typing import List, Optional

from pydantic import BaseModel

class MessageSchema(BaseModel):
    """消息数据传输对象（Pydantic 模型）"""

    id: int
    agent_id: int
    role: str
    content: Optional[str] = None
    from_checkpoint_id: Optional[str] = None
    action: Optional[str] = None
    edited_content: Optional[str] = None
    version: int
    create_time: datetime

class PromptDto(BaseModel):
    prompt: str

class KnowledgeBaseDto(BaseModel):
    collection_name: str
    description: str

class ChatDto(BaseModel):
    user_id: int
    human_content: str
    # 1-开启联网搜索 0-关闭联网搜搜
    enable_web_search: int
    knowledge_bases: List[KnowledgeBaseDto]
    is_sensitive: int
    # 1-账户有积分，允许对话；0-积分为0，走无积分死回复分路（Java 端查询后传入）
    has_points: int = 1

class ToolAllowDto(BaseModel):
    user_id: int
    agent_id: int
    choice: str
    edition: str
    enable_web_search: int
    # 1-账户有积分；0-积分为0，走无积分死回复分路（Java 端查询后传入）
    has_points: int = 1

class UpdateMessageDto(ChatDto):
    message: MessageSchema


