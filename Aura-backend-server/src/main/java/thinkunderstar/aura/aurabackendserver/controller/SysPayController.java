package thinkunderstar.aura.aurabackendserver.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import thinkunderstar.aura.aurabackendserver.common.Result;
import thinkunderstar.aura.aurabackendserver.dto.request.RechargeDto;
import thinkunderstar.aura.aurabackendserver.dto.response.PayOrderVODto;
import thinkunderstar.aura.aurabackendserver.dto.response.PaymentOrderVODto;
import thinkunderstar.aura.aurabackendserver.service.core.SysPayService;

import java.util.HashMap;
import java.util.Map;

/**
 * 充值支付路由。仅支持付款，不支持退款。
 */
@RestController
@RequestMapping("/pay")
public class SysPayController {

    private final SysPayService sysPayService;

    public SysPayController(SysPayService sysPayService) {
        this.sysPayService = sysPayService;
    }

    /**
     * 创建充值订单，返回支付宝支付表单。
     */
    @PostMapping("/recharge")
    @SaCheckLogin
    public Result<PayOrderVODto> recharge(@RequestBody RechargeDto rechargeDto) {
        return sysPayService.recharge(rechargeDto);
    }

    /**
     * 支付宝异步回调（无需登录，支付宝服务器直接 POST 表单）。
     * 必须返回纯文本 success / failure。
     * 拦截路径 /pay/notify 已在 SaTokenConfig 中放行。
     */
    @PostMapping(value = "/notify", produces = MediaType.TEXT_PLAIN_VALUE)
    public String notify(HttpServletRequest request) {
        Map<String, String> params = new HashMap<>();
        request.getParameterMap().forEach((key, values) -> {
            if (values != null && values.length > 0) {
                params.put(key, values[0]);
            }
        });
        return sysPayService.notify(params);
    }

    /**
     * 查询当前用户的充值记录（分页）。
     */
    @GetMapping("/orders")
    @SaCheckLogin
    public Result<Page<PaymentOrderVODto>> myOrders(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size) {
        return sysPayService.myOrders(page, size);
    }

    /**
     * 查询当前用户的最新积分。
     */
    @GetMapping("/points")
    @SaCheckLogin
    public Result<Long> myPoints() {
        return sysPayService.myPoints();
    }
}
