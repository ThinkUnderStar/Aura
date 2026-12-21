package thinkunderstar.aura.aurabackendserver.service.core.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import thinkunderstar.aura.aurabackendserver.config.BillingProperties;
import thinkunderstar.aura.aurabackendserver.dto.response.UsageVO;
import thinkunderstar.aura.aurabackendserver.entity.ChatUsageRecord;
import thinkunderstar.aura.aurabackendserver.entity.User;
import thinkunderstar.aura.aurabackendserver.mapper.ChatUsageRecordMapper;
import thinkunderstar.aura.aurabackendserver.service.core.BillingService;
import thinkunderstar.aura.aurabackendserver.service.wrapper.UserService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * 对话扣费实现。
 *
 * <p>关键约束：
 * <ol>
 *     <li>积分按配置单价换算，输入/输出分别计价，联网按次加收；</li>
 *     <li>扣减用 {@code GREATEST(points - cost, 0)} 原子更新，最低到 0，不会出现负数；</li>
 *     <li>pointsCost 照实计算并回传，即使余额不足只扣到 0，前端仍显示本次应消耗的积分；</li>
 *     <li>request_id 唯一索引 + 先查后插保证幂等，一条流只扣一次。</li>
 * </ol>
 */
@Slf4j
@Service
public class BillingServiceImpl implements BillingService {

    private final BillingProperties props;
    private final ChatUsageRecordMapper usageMapper;
    private final UserService userService;

    public BillingServiceImpl(BillingProperties props,
                              ChatUsageRecordMapper usageMapper,
                              UserService userService) {
        this.props = props;
        this.usageMapper = usageMapper;
        this.userService = userService;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public UsageVO charge(String requestId, Long userId, Long agentId,
                          long inputTokens, long outputTokens, int webSearch) {
        // 1. 幂等：同一 requestId 已扣过，直接返回首次结果
        List<ChatUsageRecord> exists = usageMapper.selectList(
                new LambdaQueryWrapper<ChatUsageRecord>().eq(ChatUsageRecord::getRequestId, requestId));
        if (!exists.isEmpty()) {
            return buildVO(exists.get(0), currentPoints(userId));
        }

        // 2. 换算积分：输入/输出分别计价 + 联网按次
        long cost = calcPoints(inputTokens, outputTokens, webSearch);

        // 3. 原子扣减，最低到 0（GREATEST 保证不出现负数）
        userService.lambdaUpdate()
                .eq(User::getId, userId)
                .setSql("points = GREATEST(COALESCE(points, 0) - " + cost + ", 0)")
                .update();

        // 4. 落流水（request_id 唯一索引兜底并发重复）
        ChatUsageRecord record = new ChatUsageRecord();
        record.setRequestId(requestId);
        record.setUserId(userId);
        record.setAgentId(agentId);
        record.setInputTokens(inputTokens);
        record.setOutputTokens(outputTokens);
        record.setWebSearch(webSearch);
        record.setPointsCost(cost);
        usageMapper.insert(record);

        log.info("[billing] 扣费完成: requestId={}, userId={}, agentId={}, in={}, out={}, web={}, cost={}",
                requestId, userId, agentId, inputTokens, outputTokens, webSearch, cost);

        return buildVO(record, currentPoints(userId));
    }

    /** 按配置单价把 token 换算成积分，四舍五入到整数 */
    private long calcPoints(long inputTokens, long outputTokens, int webSearch) {
        BigDecimal inputCost = BigDecimal.valueOf(inputTokens)
                .multiply(props.getInputPricePer1k())
                .divide(BigDecimal.valueOf(1000), 4, RoundingMode.HALF_UP);
        BigDecimal outputCost = BigDecimal.valueOf(outputTokens)
                .multiply(props.getOutputPricePer1k())
                .divide(BigDecimal.valueOf(1000), 4, RoundingMode.HALF_UP);
        BigDecimal webCost = BigDecimal.valueOf(Math.max(webSearch, 0))
                .multiply(BigDecimal.valueOf(props.getWebSearchPrice()));
        return inputCost.add(outputCost).add(webCost)
                .setScale(0, RoundingMode.HALF_UP).longValue();
    }

    private long currentPoints(Long userId) {
        User user = userService.getById(userId);
        return user == null || user.getPoints() == null ? 0L : user.getPoints();
    }

    private UsageVO buildVO(ChatUsageRecord record, long balance) {
        UsageVO vo = new UsageVO();
        vo.setInputTokens(record.getInputTokens() == null ? 0 : record.getInputTokens());
        vo.setOutputTokens(record.getOutputTokens() == null ? 0 : record.getOutputTokens());
        vo.setWebSearch(record.getWebSearch() == null ? 0 : record.getWebSearch());
        vo.setPointsCost(record.getPointsCost() == null ? 0 : record.getPointsCost());
        vo.setBalance(balance);
        return vo;
    }
}
