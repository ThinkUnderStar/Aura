package thinkunderstar.aura.aurabackendserver.dto.response;

import lombok.Data;

/**
 * 本次对话的 token/积分用量，通过 SSE 的 usage 事件回传前端展示。
 */
@Data
public class UsageVO {
    /** 输入 token 数 */
    private long inputTokens;
    /** 输出 token 数 */
    private long outputTokens;
    /** 是否联网（1-是 0-否） */
    private int webSearch;
    /** 本次消耗积分（照实计算，不受余额不足影响） */
    private long pointsCost;
    /** 扣费后账户剩余积分（最低为 0） */
    private long balance;
}
