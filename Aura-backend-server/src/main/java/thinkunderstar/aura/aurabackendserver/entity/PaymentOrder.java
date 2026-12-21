package thinkunderstar.aura.aurabackendserver.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 充值订单。
 *
 * <p>一次下单对应一条记录，异步回调时凭借 out_trade_no 定位订单，
 * 通过 status 的原子更新保证「同一笔订单只入账一次」的幂等性。
 */
@Data
@TableName("payment_orders")
public class PaymentOrder {

    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 商户订单号，即支付宝的 out_trade_no
     */
    private String orderNo;

    /**
     * 充值用户 ID
     */
    private Long userId;

    /**
     * 充值金额（元）
     */
    private BigDecimal amount;

    /**
     * 本次充值应得积分
     */
    private Long points;

    /**
     * 支付宝交易号，回调成功后回填
     */
    private String tradeNo;

    /**
     * 0-待支付 1-已支付（已入账） 2-已关闭
     */
    private Integer status;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;
}
