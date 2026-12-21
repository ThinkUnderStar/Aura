package thinkunderstar.aura.aurabackendserver.dto.request;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 充值下单请求。
 */
@Data
public class RechargeDto {

    /**
     * 充值金额（元），必须为正数且保留不超过 2 位小数
     */
    private BigDecimal amount;
}
