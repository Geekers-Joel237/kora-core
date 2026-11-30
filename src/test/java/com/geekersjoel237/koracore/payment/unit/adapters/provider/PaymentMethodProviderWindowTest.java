package com.geekersjoel237.koracore.payment.unit.adapters.provider;

import com.geekersjoel237.koracore.payment.adapters.out.provider.CardProvider;
import com.geekersjoel237.koracore.payment.adapters.out.provider.MobileMoneyPaymentProviderAdapter;
import com.geekersjoel237.koracore.payment.adapters.out.provider.MomoProvider;
import com.geekersjoel237.koracore.payment.adapters.out.provider.OrangeMoneyProvider;
import com.geekersjoel237.koracore.payment.adapters.out.provider.PaymentMethodProvider;
import com.geekersjoel237.koracore.payment.domain.enums.ProviderOperationType;
import com.geekersjoel237.koracore.payment.domain.vo.AuthorizationResult;
import com.geekersjoel237.koracore.shared.domain.vo.Amount;
import com.geekersjoel237.koracore.shared.domain.vo.Id;
import com.geekersjoel237.koracore.shared.domain.vo.PhoneNumber;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentMethodProviderWindowTest {

    private static final Amount AMOUNT = Amount.of(BigDecimal.valueOf(5_000), "XAF");
    private static final PhoneNumber PHONE = PhoneNumber.of("+237", "699887766");

    private final MobileMoneyPaymentProviderAdapter simulator =
            new MobileMoneyPaymentProviderAdapter("SUCCESS", false, 0, 0, 0);

    private static AuthorizationResult authorize(PaymentMethodProvider provider) {
        return provider.authorize(AMOUNT, Id.generate(), ProviderOperationType.COLLECTION, PHONE);
    }

    @Test
    void should_authorize_an_orange_money_payment_for_the_window_orange_money_is_configured_with() {
        // given
        Duration window = Duration.ofMinutes(5);
        PaymentMethodProvider orangeMoney = new OrangeMoneyProvider(simulator, window);
        Instant before = Instant.now();

        // when
        AuthorizationResult authorization = authorize(orangeMoney);

        // then
        assertThat(authorization.expiresAt()).isBetween(before.plus(window), Instant.now().plus(window));
    }

    @Test
    void should_authorize_a_momo_payment_for_the_window_momo_is_configured_with() {
        // given
        Duration window = Duration.ofMinutes(10);
        PaymentMethodProvider momo = new MomoProvider(simulator, window);
        Instant before = Instant.now();

        // when
        AuthorizationResult authorization = authorize(momo);

        // then
        assertThat(authorization.expiresAt()).isBetween(before.plus(window), Instant.now().plus(window));
    }

    @Test
    void should_authorize_a_card_payment_for_the_window_the_card_provider_is_configured_with() {
        // given
        Duration window = Duration.ofDays(7);
        PaymentMethodProvider card = new CardProvider(simulator, window);
        Instant before = Instant.now();

        // when
        AuthorizationResult authorization = authorize(card);

        // then
        assertThat(authorization.expiresAt()).isBetween(before.plus(window), Instant.now().plus(window));
    }
}
