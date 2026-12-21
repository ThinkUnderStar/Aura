from langchain_core.runnables import RunnableConfig
from langgraph.constants import START, END
from langgraph.graph import StateGraph
from app.models.state import State
from app.services.agent.nodes import llm_node, run_tool, relevant_user_memories, summarization_node, \
    save_human_session_memory, save_ai_session_memory, sensitive_content_handler, no_points_handler

#创建分支函数
def route_after_save_human(state: State,config: RunnableConfig) -> str:
    """
    保存用户对话之后的分路判断：先判积分，再判敏感词。

    两条死回复分路并列，都不调用 LLM：
    - has_points == 0（积分为0）→ no_points_handler
    - is_sensitive == 1（敏感词）→ sensitive_content_handler
    - 否则 → summarization_node 进入正常对话

    积分标志由 Java 端查询用户余额后传入（与 is_sensitive 同构）。
    :param config: 自动注入，获取传入的config
    :param state: 通信类
    :return: 前往的节点
    """
    configurable = config.get("configurable", {})
    has_points = configurable.get("has_points", 1)
    if has_points == 0:
        return "no_points_handler"
    is_sensitive = configurable.get("is_sensitive", 0)
    if is_sensitive == 1:
        return "sensitive_content_handler"
    return "summarization_node"

#创建图
graph = StateGraph(State)

#添加节点
graph.add_node("relevant_user_memories",relevant_user_memories)
graph.add_node("save_human_session_memory",save_human_session_memory)
graph.add_node("sensitive_content_handler",sensitive_content_handler)
graph.add_node("no_points_handler",no_points_handler)
graph.add_node("summarization_node",summarization_node)
graph.add_node("llm_node",llm_node)
graph.add_node("run_tool",run_tool)
graph.add_node("save_ai_session_memory",save_ai_session_memory)

#添加边
graph.add_edge(START,"relevant_user_memories")
graph.add_edge("relevant_user_memories","save_human_session_memory")
graph.add_conditional_edges("save_human_session_memory",route_after_save_human)
graph.add_edge("summarization_node","llm_node")
graph.add_edge("run_tool","summarization_node")
graph.add_edge("sensitive_content_handler","save_ai_session_memory")
graph.add_edge("no_points_handler","save_ai_session_memory")
graph.add_edge("save_ai_session_memory",END)

# 由于postgresql导入原因，编译部分转到了postgresql.connect包下了
