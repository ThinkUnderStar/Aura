package thinkunderstar.aura.aurabackendserver.service.core;

import thinkunderstar.aura.aurabackendserver.dto.response.UsageVO;

/**
 * 对话 token 扣费服务。
 */
public interface BillingService {

    /**
     * 按本轮 token 用量换算积分、扣减账户余额并落一条流水。
     *
     * <p>幂等：同一个 requestId 只扣一次，重复调用返回首次的扣费结果。
     * 余额不足时扣到 0 为止，但 pointsCost 仍照实返回用于前端展示。
     *
     * @param requestId    本次对话请求 ID（UUID）
     * @param userId       用户 ID
     * @param agentId      Agent ID
     * @param inputTokens  输入 token 数
     * @param outputTokens 输出 token 数
     * @param webSearch    是否联网（1-是 0-否）
     * @return 本次用量与扣费结果
     */
    UsageVO charge(String requestId, Long userId, Long agentId,
                   long inputTokens, long outputTokens, int webSearch);
}
