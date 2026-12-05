package com.geekersjoel237.koracore.payment.adapters.out.provider;

import com.geekersjoel237.koracore.payment.domain.enums.PaymentMethod;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
public class MomoProvider extends SimulatedPaymentMethodProvider {

    public MomoProvider(MobileMoneyPaymentProviderAdapter simulator,
            @Value("${kora.provider.momo.authorization-window:15m}") Duration authorizationWindow) {
        super(PaymentMethod.MOBILE_MONEY, simulator, authorizationWindow);
    }
}
