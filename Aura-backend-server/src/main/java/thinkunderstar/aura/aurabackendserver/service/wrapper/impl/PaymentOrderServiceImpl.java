package thinkunderstar.aura.aurabackendserver.service.wrapper.impl;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import thinkunderstar.aura.aurabackendserver.entity.PaymentOrder;
import thinkunderstar.aura.aurabackendserver.mapper.PaymentOrderMapper;
import thinkunderstar.aura.aurabackendserver.service.wrapper.PaymentOrderService;

@Service
public class PaymentOrderServiceImpl extends ServiceImpl<PaymentOrderMapper, PaymentOrder>
        implements PaymentOrderService {
}
