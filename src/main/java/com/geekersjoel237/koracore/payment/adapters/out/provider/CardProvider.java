package com.geekersjoel237.koracore.payment.adapters.out.provider;

import com.geekersjoel237.koracore.payment.domain.enums.PaymentMethod;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
public class CardProvider extends SimulatedPaymentMethodProvider {

    public CardProvider(MobileMoneyPaymentProviderAdapter simulator,
            @Value("${kora.provider.card.authorization-window:15m}") Duration authorizationWindow) {
        super(PaymentMethod.CARD, simulator, authorizationWindow);
    }
}
