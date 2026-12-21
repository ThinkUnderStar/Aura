package thinkunderstar.aura.aurabackendserver.config;

import com.alipay.api.AlipayClient;
import com.alipay.api.DefaultAlipayClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 支付宝开放平台配置。
 *
 * <p>沙箱与生产使用同一套代码，仅通过 application.yaml 中的 alipay.server-url 切换网关：
 * <ul>
 *     <li>沙箱：https://openapi-sandbox.dl.alipaydev.com/gateway.do</li>
 *     <li>生产：https://openapi.alipay.com/gateway.do</li>
 * </ul>
 * 私钥等敏感信息只放在被 .gitignore 忽略的 application.yaml 中，不写入 example 样板。
 */
@Configuration
public class AlipayConfiguration {

    @Value("${alipay.server-url:https://openapi-sandbox.dl.alipaydev.com/gateway.do}")
    private String serverUrl;

    @Value("${alipay.app-id}")
    private String appId;

    @Value("${alipay.private-key}")
    private String privateKey;

    @Value("${alipay.alipay-public-key}")
    private String alipayPublicKey;

    @Value("${alipay.sign-type:RSA2}")
    private String signType;

    @Value("${alipay.charset:UTF-8}")
    private String charset;

    @Value("${alipay.format:json}")
    private String format;

    @Value("${alipay.notify-url}")
    private String notifyUrl;

    @Value("${alipay.return-url}")
    private String returnUrl;

    /**
     * 全局唯一的 AlipayClient，供下单、查询、退款、回调验签等各业务复用。
     */
    @Bean
    public AlipayClient alipayClient() {
        return new DefaultAlipayClient(
                serverUrl, appId, privateKey, format, charset, alipayPublicKey, signType);
    }

    public String getServerUrl() {
        return serverUrl;
    }

    public String getAppId() {
        return appId;
    }

    public String getAlipayPublicKey() {
        return alipayPublicKey;
    }

    public String getSignType() {
        return signType;
    }

    public String getCharset() {
        return charset;
    }

    public String getFormat() {
        return format;
    }

    public String getNotifyUrl() {
        return notifyUrl;
    }

    public String getReturnUrl() {
        return returnUrl;
    }
}
