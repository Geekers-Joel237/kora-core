package com.geekersjoel237.koracore.payment.unit.domain.transaction;

import com.geekersjoel237.koracore.payment.domain.enums.PaymentMethod;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class PaymentMethodTest {

    @ParameterizedTest
    @CsvSource({
            "CARD, CARD",
            "ORANGE_MONEY, ORANGE_MONEY", "OM, ORANGE_MONEY",
            "MOBILE_MONEY, MOBILE_MONEY", "MOMO, MOBILE_MONEY",
            "WALLET, WALLET"})
    void should_read_a_payment_method_from_its_name_or_its_short_code(String value, PaymentMethod expected) {
        // given
        String received = value;

        // when
        PaymentMethod method = PaymentMethod.fromValue(received);

        // then
        assertThat(method).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"om", " Momo ", "orange_money"})
    void should_read_a_payment_method_whatever_its_case_and_surrounding_spaces(String value) {
        // given
        String received = value;

        // when
        PaymentMethod method = PaymentMethod.fromValue(received);

        // then
        assertThat(method).isNotNull();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "   ")
    void should_refuse_a_blank_payment_method(String value) {
        // given
        String blank = value;

        // when
        Throwable thrown = catchThrowable(() -> PaymentMethod.fromValue(blank));

        // then
        assertThat(thrown)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Error, cannot accept empty payment method !");
    }

    @Test
    void should_refuse_and_name_an_unknown_payment_method() {
        // given
        String unknown = "PAYPAL";

        // when
        Throwable thrown = catchThrowable(() -> PaymentMethod.fromValue(unknown));

        // then
        assertThat(thrown)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Unknown payment method: PAYPAL");
    }

    @Test
    void should_answer_its_short_code_for_each_payment_method() {
        // given
        PaymentMethod[] methods = PaymentMethod.values();

        // when
        Map<PaymentMethod, String> codes = java.util.Arrays.stream(methods)
                .collect(java.util.stream.Collectors.toMap(m -> m, PaymentMethod::value));

        // then
        assertThat(codes).containsExactlyInAnyOrderEntriesOf(Map.of(
                PaymentMethod.CARD, "CARD",
                PaymentMethod.ORANGE_MONEY, "OM",
                PaymentMethod.MOBILE_MONEY, "MOMO",
                PaymentMethod.WALLET, "WALLET"));
    }
}
