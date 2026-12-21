package thinkunderstar.aura.aurabackendserver.dto.response;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 充值订单展示 VO（用于「我的充值记录」）。
 */
@Data
public class PaymentOrderVODto {

    private String orderNo;
    private BigDecimal amount;
    private Long points;

    /**
     * 0-待支付 1-已支付（已入账） 2-已关闭
     */
    private Integer status;

    private LocalDateTime createTime;
}
