package com.geekersjoel237.koracore.payment.unit.adapters.provider;

import com.geekersjoel237.koracore.payment.adapters.out.provider.CardProvider;
import com.geekersjoel237.koracore.payment.adapters.out.provider.MobileMoneyPaymentProviderAdapter;
import com.geekersjoel237.koracore.payment.adapters.out.provider.MomoProvider;
import com.geekersjoel237.koracore.payment.adapters.out.provider.OrangeMoneyProvider;
import com.geekersjoel237.koracore.payment.adapters.out.provider.PaymentMethodProvider;
import com.geekersjoel237.koracore.payment.adapters.out.provider.PaymentProviderRouter;
import com.geekersjoel237.koracore.payment.domain.enums.PaymentMethod;
import com.geekersjoel237.koracore.payment.domain.enums.ProviderOperationType;
import com.geekersjoel237.koracore.payment.domain.vo.AuthorizationResult;
import com.geekersjoel237.koracore.payment.domain.vo.CaptureResult;
import com.geekersjoel237.koracore.payment.domain.vo.ReverseResult;
import com.geekersjoel237.koracore.shared.domain.vo.Amount;
import com.geekersjoel237.koracore.shared.domain.vo.Id;
import com.geekersjoel237.koracore.shared.domain.vo.PhoneNumber;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class PaymentProviderRouterTest {

    private static final Amount AMOUNT = Amount.of(BigDecimal.valueOf(5_000), "XAF");
    private static final PhoneNumber PHONE = PhoneNumber.of("+237", "699887766");
    private static final Duration WINDOW = Duration.ofMinutes(15);

    private final RecordingProvider orangeMoney = new RecordingProvider(PaymentMethod.ORANGE_MONEY);
    private final RecordingProvider momo = new RecordingProvider(PaymentMethod.MOBILE_MONEY);
    private final PaymentProviderRouter router = new PaymentProviderRouter(List.of(orangeMoney, momo));

    @Test
    void should_send_every_step_of_a_payment_to_the_provider_of_its_method() {
        // given
        PaymentMethod method = PaymentMethod.MOBILE_MONEY;

        // when
        router.authorize(AMOUNT, method, Id.generate(), ProviderOperationType.COLLECTION, PHONE);
        router.capture(method, "auth-ref", Id.generate());
        router.reverse(method, "auth-ref", AMOUNT, Id.generate());

        // then
        assertThat(momo.calls).containsExactly("authorize", "capture", "reverse");
        assertThat(orangeMoney.calls).isEmpty();
    }

    @Test
    void should_refuse_a_method_no_provider_serves() {
        // given
        PaymentMethod unserved = PaymentMethod.CARD;

        // when
        Throwable thrown = catchThrowable(() -> router.authorize(AMOUNT, unserved, Id.generate(),
                ProviderOperationType.COLLECTION, PHONE));

        // then
        assertThat(thrown)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("CARD");
    }

    @Test
    void should_refuse_two_providers_serving_the_same_method() {
        // given
        var twice = List.<PaymentMethodProvider>of(orangeMoney, new RecordingProvider(PaymentMethod.ORANGE_MONEY));

        // when
        Throwable thrown = catchThrowable(() -> new PaymentProviderRouter(twice));

        // then
        assertThat(thrown)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ORANGE_MONEY");
    }

    @ParameterizedTest
    @EnumSource(value = PaymentMethod.class, names = {"CARD", "ORANGE_MONEY", "MOBILE_MONEY"})
    void should_give_its_provider_to_every_method_paid_outside_the_wallet(PaymentMethod method) {
        // given
        var simulator = new MobileMoneyPaymentProviderAdapter("SUCCESS", false, 0, 0, 0);
        var wired = new PaymentProviderRouter(List.of(
                new OrangeMoneyProvider(simulator, WINDOW), new MomoProvider(simulator, WINDOW), new CardProvider(simulator, WINDOW)));

        // when
        Throwable thrown = catchThrowable(() -> {
            AuthorizationResult authorization = wired.authorize(AMOUNT, method, Id.generate(),
                    ProviderOperationType.COLLECTION, PHONE);
            wired.capture(method, authorization.providerReference(), Id.generate());
            wired.reverse(method, authorization.providerReference(), AMOUNT, Id.generate());
        });

        // then
        assertThat(thrown).isNull();
    }

    @Test
    void should_move_wallet_money_without_any_provider() {
        // given
        var simulator = new MobileMoneyPaymentProviderAdapter("SUCCESS", false, 0, 0, 0);
        var wired = new PaymentProviderRouter(List.of(
                new OrangeMoneyProvider(simulator, WINDOW), new MomoProvider(simulator, WINDOW), new CardProvider(simulator, WINDOW)));

        // when
        Throwable thrown = catchThrowable(() -> wired.capture(PaymentMethod.WALLET, "ref", Id.generate()));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    private static final class RecordingProvider implements PaymentMethodProvider {

        private final PaymentMethod method;
        private final List<String> calls = new ArrayList<>();

        private RecordingProvider(PaymentMethod method) {
            this.method = method;
        }

        @Override
        public PaymentMethod method() {
            return method;
        }

        @Override
        public AuthorizationResult authorize(Amount amount, Id correlationId,
                                             ProviderOperationType operationType, PhoneNumber customerPhone) {
            calls.add("authorize");
            return new AuthorizationResult("auth-ref", Instant.now());
        }

        @Override
        public CaptureResult capture(String authorizationReference, Id correlationId) {
            calls.add("capture");
            return new CaptureResult("capture-ref");
        }

        @Override
        public ReverseResult reverse(String reference, Amount amount, Id correlationId) {
            calls.add("reverse");
            return new ReverseResult("reverse-ref");
        }
    }
}
