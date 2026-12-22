package thinkunderstar.aura.aurabackendserver.service.core.impl;

import cn.dev33.satoken.stp.StpUtil;
import com.alipay.api.AlipayApiException;
import com.alipay.api.AlipayClient;
import com.alipay.api.domain.AlipayTradePagePayModel;
import com.alipay.api.internal.util.AlipaySignature;
import com.alipay.api.request.AlipayTradePagePayRequest;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import thinkunderstar.aura.aurabackendserver.common.Result;
import thinkunderstar.aura.aurabackendserver.config.AlipayConfiguration;
import thinkunderstar.aura.aurabackendserver.dto.request.RechargeDto;
import thinkunderstar.aura.aurabackendserver.dto.response.PayOrderVODto;
import thinkunderstar.aura.aurabackendserver.dto.response.PaymentOrderVODto;
import thinkunderstar.aura.aurabackendserver.entity.PaymentOrder;
import thinkunderstar.aura.aurabackendserver.entity.User;
import thinkunderstar.aura.aurabackendserver.exception.BusinessException;
import thinkunderstar.aura.aurabackendserver.service.core.SysPayService;
import thinkunderstar.aura.aurabackendserver.service.wrapper.PaymentOrderService;
import thinkunderstar.aura.aurabackendserver.service.wrapper.UserService;
import thinkunderstar.aura.aurabackendserver.util.RedisTokenBucketLimiter;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 充值/积分入账核心实现。
 *
 * <p>只支持付款，不支持退款。资金相关的关键约束：
 * <ol>
 *     <li>金额范围校验，超出直接拒绝；</li>
 *     <li>积分按固定比例换算（1 元 = 100 积分）；</li>
 *     <li>异步回调必须验签、校验 app_id、校验金额与订单一致；</li>
 *     <li>订单状态用 Compare-And-Set 原子更新，保证一笔订单只入账一次（幂等）。</li>
 * </ol>
 */
@Slf4j
@Service
public class SysPayServiceImpl implements SysPayService {

    /** 1 元兑换的积分数 */
    public static final long POINTS_PER_YUAN = 100L;

    /** 单笔充值金额下限（元） */
    private static final BigDecimal MIN_AMOUNT = new BigDecimal("0.01");

    /** 单笔充值金额上限（元），防止异常大额订单 */
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("10000");

    private static final int STATUS_PENDING = 0;
    private static final int STATUS_PAID = 1;

    private final AlipayClient alipayClient;
    private final AlipayConfiguration alipayConfig;
    private final PaymentOrderService paymentOrderService;
    private final UserService userService;
    private final RedisTokenBucketLimiter limiter;

    public SysPayServiceImpl(AlipayClient alipayClient,
                             AlipayConfiguration alipayConfig,
                             PaymentOrderService paymentOrderService,
                             UserService userService,
                             RedisTokenBucketLimiter limiter) {
        this.alipayClient = alipayClient;
        this.alipayConfig = alipayConfig;
        this.paymentOrderService = paymentOrderService;
        this.userService = userService;
        this.limiter = limiter;
    }

    @Override
    public Result<PayOrderVODto> recharge(RechargeDto rechargeDto) {
        if (rechargeDto == null || rechargeDto.getAmount() == null) {
            throw new BusinessException("充值金额不能为空");
        }

        BigDecimal amount = rechargeDto.getAmount().setScale(2, RoundingMode.HALF_UP);
        if (amount.compareTo(MIN_AMOUNT) < 0 || amount.compareTo(MAX_AMOUNT) > 0) {
            throw new BusinessException("充值金额需在 " + MIN_AMOUNT.toPlainString()
                    + " 元到 " + MAX_AMOUNT.toPlainString() + " 元之间");
        }

        long userId = StpUtil.getLoginIdAsLong();
        if (!limiter.tryAcquireByUser(String.valueOf(userId), 5, 1)) {
            throw new BusinessException("下单过于频繁，请稍后再试");
        }

        long points = amount.multiply(BigDecimal.valueOf(POINTS_PER_YUAN))
                .setScale(0, RoundingMode.DOWN).longValue();
        String orderNo = generateOrderNo();

        // 落库待支付订单
        PaymentOrder order = new PaymentOrder();
        order.setOrderNo(orderNo);
        order.setUserId(userId);
        order.setAmount(amount);
        order.setPoints(points);
        order.setStatus(STATUS_PENDING);
        paymentOrderService.save(order);

        // 本地生成带签名的支付表单，不发起网络请求
        String payForm = buildPayForm(orderNo, amount, "Aura 积分充值");

        PayOrderVODto vo = new PayOrderVODto();
        vo.setOrderNo(orderNo);
        vo.setAmount(amount);
        vo.setPoints(points);
        vo.setPayForm(payForm);
        return Result.success(vo);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public String notify(Map<String, String> params) {
        try {
            // 1. 验签
            boolean signOk = AlipaySignature.rsaCheckV1(
                    params, alipayConfig.getAlipayPublicKey(),
                    alipayConfig.getCharset(), alipayConfig.getSignType());
            if (!signOk) {
                log.warn("[alipay notify] 验签失败，检查支付宝公钥是否正确(非应用公钥)");
                return "failure";
            }

            // 2. 校验 app_id
            if (!alipayConfig.getAppId().equals(params.get("app_id"))) {
                log.warn("[alipay notify] app_id 不匹配: {}", params.get("app_id"));
                return "failure";
            }

            // 3. 只处理成功交易状态
            String tradeStatus = params.get("trade_status");
            if (!"TRADE_SUCCESS".equals(tradeStatus) && !"TRADE_FINISHED".equals(tradeStatus)) {
                // 等待买家付款等状态无需入账，但要回 success 避免支付宝持续重试
                log.info("[alipay notify] 忽略中间状态 trade_status={}", tradeStatus);
                return "success";
            }

            // 4. 定位订单并校验金额
            String orderNo = params.get("out_trade_no");
            PaymentOrder order = paymentOrderService.getOne(
                    new LambdaQueryWrapper<PaymentOrder>().eq(PaymentOrder::getOrderNo, orderNo));
            if (order == null) {
                log.warn("[alipay notify] 订单不存在: {}", orderNo);
                return "failure";
            }

            BigDecimal paidAmount = new BigDecimal(params.get("total_amount"));
            if (order.getAmount().compareTo(paidAmount.setScale(2, RoundingMode.HALF_UP)) != 0) {
                log.warn("[alipay notify] 金额不一致: orderNo={}, expect={}, actual={}",
                        orderNo, order.getAmount(), paidAmount);
                return "failure";
            }

            // 5. 幂等：仅当订单仍处于待支付时，原子更新为已支付
            LambdaUpdateWrapper<PaymentOrder> updateWrapper = new LambdaUpdateWrapper<PaymentOrder>()
                    .eq(PaymentOrder::getId, order.getId())
                    .eq(PaymentOrder::getStatus, STATUS_PENDING)
                    .set(PaymentOrder::getStatus, STATUS_PAID)
                    .set(PaymentOrder::getTradeNo, params.get("trade_no"));
            boolean updated = paymentOrderService.update(updateWrapper);
            if (!updated) {
                // 已被其他回调处理过，说明是重复通知，直接确认
                log.info("[alipay notify] 重复通知，订单已入账: {}", orderNo);
                return "success";
            }

            // 6. 积分入账（原子自增，不用先读后写，避免并发覆盖）
            boolean pointsUpdated = userService.lambdaUpdate()
                    .eq(User::getId, order.getUserId())
                    .setSql("points = COALESCE(points, 0) + " + order.getPoints())
                    .update();
            if (!pointsUpdated) {
                // 用户不存在时回滚订单状态，避免出现"已支付但积分没入账"
                throw new IllegalStateException("用户不存在，积分入账失败: userId=" + order.getUserId());
            }
            log.info("[alipay notify] 入账成功: orderNo={}, userId={}, points={}",
                    orderNo, order.getUserId(), order.getPoints());
            return "success";
        } catch (AlipayApiException e) {
            log.error("[alipay notify] 验签异常", e);
            return "failure";
        } catch (Exception e) {
            log.error("[alipay notify] 处理异常", e);
            return "failure";
        }
    }

    @Override
    public Result<Page<PaymentOrderVODto>> myOrders(int page, int size) {
        long userId = StpUtil.getLoginIdAsLong();
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 50);
        Page<PaymentOrder> orderPage = paymentOrderService.page(
                new Page<>(safePage, safeSize),
                new LambdaQueryWrapper<PaymentOrder>()
                        .eq(PaymentOrder::getUserId, userId)
                        .orderByDesc(PaymentOrder::getCreateTime)
                        .orderByDesc(PaymentOrder::getId));
        Page<PaymentOrderVODto> result = new Page<>(
                orderPage.getCurrent(), orderPage.getSize(), orderPage.getTotal());
        List<PaymentOrderVODto> records = new ArrayList<>();
        for (PaymentOrder order : orderPage.getRecords()) {
            PaymentOrderVODto vo = new PaymentOrderVODto();
            vo.setOrderNo(order.getOrderNo());
            vo.setAmount(order.getAmount());
            vo.setPoints(order.getPoints());
            vo.setStatus(order.getStatus());
            vo.setCreateTime(order.getCreateTime());
            records.add(vo);
        }
        result.setRecords(records);
        return Result.success(result);
    }

    @Override
    public Result<Long> myPoints() {
        long userId = StpUtil.getLoginIdAsLong();
        User user = userService.getById(userId);
        return Result.success(user == null ? 0L : user.getPoints());
    }

    private String buildPayForm(String orderNo, BigDecimal amount, String subject) {
        AlipayTradePagePayRequest request = new AlipayTradePagePayRequest();
        request.setNotifyUrl(alipayConfig.getNotifyUrl());
        request.setReturnUrl(alipayConfig.getReturnUrl());

        AlipayTradePagePayModel model = new AlipayTradePagePayModel();
        model.setOutTradeNo(orderNo);
        model.setProductCode("FAST_INSTANT_TRADE_PAY");
        model.setSubject(subject);
        model.setTotalAmount(amount.setScale(2, RoundingMode.HALF_UP).toPlainString());
        model.setTimeoutExpress("30m");
        request.setBizModel(model);

        try {
            return alipayClient.pageExecute(request, "POST").getBody();
        } catch (AlipayApiException e) {
            throw new BusinessException("生成支付表单失败: " + e.getErrMsg());
        }
    }

    private String generateOrderNo() {
        String time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
        String uuid = UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
        return "AURA" + time + uuid;
    }
}
