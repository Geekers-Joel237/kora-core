package com.geekersjoel237.koracore.payment.adapters.out.provider;

import com.geekersjoel237.koracore.payment.domain.enums.PaymentMethod;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
public class OrangeMoneyProvider extends SimulatedPaymentMethodProvider {

    public OrangeMoneyProvider(MobileMoneyPaymentProviderAdapter simulator,
            @Value("${kora.provider.orange-money.authorization-window:15m}") Duration authorizationWindow) {
        super(PaymentMethod.ORANGE_MONEY, simulator, authorizationWindow);
    }
}
