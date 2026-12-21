package thinkunderstar.aura.aurabackendserver.dto.response;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 充值下单结果：返回给前端支付宝支付表单，由前端自动提交跳转收银台。
 */
@Data
public class PayOrderVODto {

    /**
     * 商户订单号，可用于后续查单
     */
    private String orderNo;

    /**
     * 充值金额（元）
     */
    private BigDecimal amount;

    /**
     * 本次充值可获得的积分（按 1 元 = 100 积分换算）
     */
    private Long points;

    /**
     * 支付宝电脑网站支付表单 HTML（已签名，前端写入 DOM 后自动提交）
     */
    private String payForm;
}
