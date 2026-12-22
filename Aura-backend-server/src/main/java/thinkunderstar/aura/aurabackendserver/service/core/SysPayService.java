package thinkunderstar.aura.aurabackendserver.service.core;

import thinkunderstar.aura.aurabackendserver.common.Result;
import thinkunderstar.aura.aurabackendserver.dto.request.RechargeDto;
import thinkunderstar.aura.aurabackendserver.dto.response.PayOrderVODto;
import thinkunderstar.aura.aurabackendserver.dto.response.PaymentOrderVODto;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;

import java.util.Map;

public interface SysPayService {

    /**
     * 创建充值订单并返回支付宝支付表单。
     *
     * @param rechargeDto 充值金额
     * @return 支付表单 HTML + 订单信息
     */
    Result<PayOrderVODto> recharge(RechargeDto rechargeDto);

    /**
     * 支付宝异步回调：验签 → 校验订单/金额 → 幂等入账积分。
     * <p>必须返回纯文本 "success" 或 "failure"，支付宝据此判断是否重试。
     *
     * @param params 支付宝回调表单参数
     * @return "success" 或 "failure"
     */
    String notify(Map<String, String> params);

    /**
     * 查询当前用户的充值记录（分页）。
     *
     * @param page 页码，从 1 开始
     * @param size 每页条数
     */
    Result<Page<PaymentOrderVODto>> myOrders(int page, int size);

    /**
     * 查询当前用户的最新积分。
     */
    Result<Long> myPoints();
}
