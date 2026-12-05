package com.geekersjoel237.koracore.shared.unit.domain;

import com.geekersjoel237.koracore.shared.domain.exception.CurrencyMismatchException;
import com.geekersjoel237.koracore.shared.domain.vo.Amount;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class AmountTest {

    private static Amount xaf(long value) {
        return Amount.of(BigDecimal.valueOf(value), "XAF");
    }

    @Test
    void should_create_amount_when_value_and_currency_are_valid() {
        // given
        BigDecimal value = BigDecimal.valueOf(100);

        // when
        Amount amount = Amount.of(value, "XAF");

        // then
        assertThat(amount.value()).isEqualByComparingTo(value);
        assertThat(amount.currency()).isEqualTo("XAF");
    }

    @Test
    void should_create_amount_when_value_is_zero() {
        // given
        BigDecimal value = BigDecimal.ZERO;

        // when
        Amount amount = Amount.of(value, "XAF");

        // then
        assertThat(amount.value()).isEqualByComparingTo(value);
    }

    @Test
    void should_handle_decimal_precision_without_floating_point_error() {
        // given
        Amount tenth = Amount.of(new BigDecimal("0.1"), "XAF");
        Amount fifth = Amount.of(new BigDecimal("0.2"), "XAF");

        // when
        Amount result = tenth.add(fifth);

        // then
        assertThat(result.value()).isEqualTo(new BigDecimal("0.3"));
    }

    @Test
    void should_throw_when_value_is_null() {
        // given
        BigDecimal value = null;

        // when
        Throwable thrown = catchThrowable(() -> Amount.of(value, "XAF"));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_throw_when_value_is_negative() {
        // given
        BigDecimal value = BigDecimal.valueOf(-1);

        // when
        Throwable thrown = catchThrowable(() -> Amount.of(value, "XAF"));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_throw_when_currency_is_null() {
        // given
        String currency = null;

        // when
        Throwable thrown = catchThrowable(() -> Amount.of(BigDecimal.valueOf(100), currency));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_throw_when_currency_is_blank() {
        // given
        String currency = "";

        // when
        Throwable thrown = catchThrowable(() -> Amount.of(BigDecimal.valueOf(100), currency));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_return_correct_sum_when_adding_two_amounts() {
        // given
        Amount hundred = xaf(100);
        Amount fifty = xaf(50);

        // when
        Amount result = hundred.add(fifty);

        // then
        assertThat(result).isEqualTo(xaf(150));
    }

    @Test
    void should_not_mutate_original_when_adding() {
        // given
        Amount original = xaf(100);

        // when
        original.add(xaf(50));

        // then
        assertThat(original.value()).isEqualTo(BigDecimal.valueOf(100));
    }

    @Test
    void should_throw_when_adding_different_currencies() {
        // given
        Amount francs = xaf(100);
        Amount euros = Amount.of(BigDecimal.valueOf(50), "EUR");

        // when
        Throwable thrown = catchThrowable(() -> francs.add(euros));

        // then
        assertThat(thrown).isInstanceOf(CurrencyMismatchException.class);
    }

    @Test
    void should_return_correct_difference_when_subtracting() {
        // given
        Amount hundred = xaf(100);
        Amount fifty = xaf(50);

        // when
        Amount result = hundred.subtract(fifty);

        // then
        assertThat(result).isEqualTo(xaf(50));
    }

    @Test
    void should_return_zero_when_subtracting_equal_amounts() {
        // given
        Amount hundred = xaf(100);

        // when
        Amount result = hundred.subtract(xaf(100));

        // then
        assertThat(result).isEqualTo(xaf(0));
    }

    @Test
    void should_not_mutate_original_when_subtracting() {
        // given
        Amount original = xaf(100);

        // when
        original.subtract(xaf(50));

        // then
        assertThat(original.value()).isEqualTo(BigDecimal.valueOf(100));
    }

    @Test
    void should_throw_when_subtracting_more_than_available() {
        // given
        Amount hundred = xaf(100);
        Amount more = xaf(150);

        // when
        Throwable thrown = catchThrowable(() -> hundred.subtract(more));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_throw_when_subtracting_different_currencies() {
        // given
        Amount francs = xaf(100);
        Amount euros = Amount.of(BigDecimal.valueOf(50), "EUR");

        // when
        Throwable thrown = catchThrowable(() -> francs.subtract(euros));

        // then
        assertThat(thrown).isInstanceOf(CurrencyMismatchException.class);
    }

    @Test
    void should_return_true_when_first_amount_is_greater() {
        // given
        Amount hundred = xaf(100);

        // when
        boolean greater = hundred.isGreaterThan(xaf(50));

        // then
        assertThat(greater).isTrue();
    }

    @Test
    void should_return_false_when_first_amount_is_less() {
        // given
        Amount fifty = xaf(50);

        // when
        boolean greater = fifty.isGreaterThan(xaf(100));

        // then
        assertThat(greater).isFalse();
    }

    @Test
    void should_return_false_when_amounts_are_equal_for_isGreaterThan() {
        // given
        Amount hundred = xaf(100);

        // when
        boolean greater = hundred.isGreaterThan(xaf(100));

        // then
        assertThat(greater).isFalse();
    }

    @Test
    void should_throw_when_comparing_different_currencies_with_isGreaterThan() {
        // given
        Amount francs = xaf(100);
        Amount euros = Amount.of(BigDecimal.valueOf(50), "EUR");

        // when
        Throwable thrown = catchThrowable(() -> francs.isGreaterThan(euros));

        // then
        assertThat(thrown).isInstanceOf(CurrencyMismatchException.class);
    }

    @Test
    void should_return_true_when_amounts_are_equal() {
        // given
        Amount hundred = xaf(100);

        // when
        boolean atLeast = hundred.isGreaterThanOrEqual(xaf(100));

        // then
        assertThat(atLeast).isTrue();
    }

    @Test
    void should_return_true_when_first_is_greater() {
        // given
        Amount hundredFifty = xaf(150);

        // when
        boolean atLeast = hundredFifty.isGreaterThanOrEqual(xaf(100));

        // then
        assertThat(atLeast).isTrue();
    }

    @Test
    void should_return_false_when_first_is_less() {
        // given
        Amount fifty = xaf(50);

        // when
        boolean atLeast = fifty.isGreaterThanOrEqual(xaf(100));

        // then
        assertThat(atLeast).isFalse();
    }

    @Test
    void should_be_equal_when_same_value_and_currency() {
        // given
        Amount first = xaf(100);

        // when
        Amount second = xaf(100);

        // then
        assertThat(second).isEqualTo(first);
    }

    @Test
    void should_not_be_equal_when_different_currency() {
        // given
        Amount francs = xaf(100);

        // when
        Amount euros = Amount.of(BigDecimal.valueOf(100), "EUR");

        // then
        assertThat(euros).isNotEqualTo(francs);
    }

    @Test
    void should_not_be_equal_when_different_value() {
        // given
        Amount hundred = xaf(100);

        // when
        Amount twoHundred = xaf(200);

        // then
        assertThat(twoHundred).isNotEqualTo(hundred);
    }

    @Test
    void should_return_true_when_value_is_positive() {
        // given
        Amount hundred = xaf(100);

        // when
        boolean positive = hundred.isStrictPositive();

        // then
        assertThat(positive).isTrue();
    }

    @Test
    void should_return_false_when_value_is_zero() {
        // given
        Amount zero = xaf(0);

        // when
        boolean positive = zero.isStrictPositive();

        // then
        assertThat(positive).isFalse();
    }

    @Test
    void should_return_false_when_value_is_zero_with_decimals() {
        // given
        Amount zero = Amount.of(new BigDecimal("0.00"), "XAF");

        // when
        boolean positive = zero.isStrictPositive();

        // then
        assertThat(positive).isFalse();
    }

    @Test
    void should_return_true_when_same_value_and_currency_via_amount_equals() {
        // given
        Amount first = Amount.of(new BigDecimal("100"), "XAF");

        // when
        boolean equal = first.equals(Amount.of(new BigDecimal("100"), "XAF"));

        // then
        assertThat(equal).isTrue();
    }

    @Test
    void should_return_true_when_same_value_different_scale() {
        // given
        Amount twoDecimals = Amount.of(new BigDecimal("100.00"), "XAF");

        // when
        boolean equal = twoDecimals.equals(Amount.of(new BigDecimal("100.0"), "XAF"));

        // then
        assertThat(equal)
                .describedAs("equality compares values, not scales")
                .isTrue();
    }

    @Test
    void should_return_false_when_different_value_via_amount_equals() {
        // given
        Amount hundred = Amount.of(new BigDecimal("100"), "XAF");

        // when
        boolean equal = hundred.equals(Amount.of(new BigDecimal("200"), "XAF"));

        // then
        assertThat(equal).isFalse();
    }

    @Test
    void should_return_false_when_different_currency_via_amount_equals() {
        // given
        Amount francs = Amount.of(new BigDecimal("100"), "XAF");

        // when
        boolean equal = francs.equals(Amount.of(new BigDecimal("100"), "EUR"));

        // then
        assertThat(equal).isFalse();
    }

    @Test
    void should_return_false_when_other_is_null() {
        // given
        Amount hundred = Amount.of(new BigDecimal("100"), "XAF");

        // when
        boolean equal = hundred.equals(null);

        // then
        assertThat(equal).isFalse();
    }
}
