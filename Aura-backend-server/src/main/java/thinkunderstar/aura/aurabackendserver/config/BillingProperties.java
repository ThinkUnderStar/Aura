package thinkunderstar.aura.aurabackendserver.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * 对话计费单价配置（application.yaml 中 billing.*）。
 *
 * <p>单价可按运营需要调整，无需改代码：
 * <ul>
 *     <li>input-price-per-1k：每千输入 token 消耗的积分</li>
 *     <li>output-price-per-1k：每千输出 token 消耗的积分</li>
 *     <li>web-search-price：每次联网搜索消耗的积分</li>
 * </ul>
 */
@Data
@Component
@ConfigurationProperties(prefix = "billing")
public class BillingProperties {

    /** 每千输入 token 的积分 */
    private BigDecimal inputPricePer1k = new BigDecimal("0.4");

    /** 每千输出 token 的积分 */
    private BigDecimal outputPricePer1k = new BigDecimal("1.6");

    /** 每次联网搜索的积分 */
    private long webSearchPrice = 2L;
}
