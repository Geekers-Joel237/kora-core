package com.geekersjoel237.koracore.payment.unit.domain.account;

import com.geekersjoel237.koracore.payment.domain.vo.Balance;
import com.geekersjoel237.koracore.shared.domain.exception.CurrencyMismatchException;
import com.geekersjoel237.koracore.payment.domain.exception.InsufficientFundsException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import com.geekersjoel237.koracore.shared.domain.vo.Amount;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class BalanceTest {

    private static Amount xaf(long value) {
        return Amount.of(BigDecimal.valueOf(value), "XAF");
    }

    @Test
    void should_create_balance_when_amount_is_valid() {
        // given
        Amount hundred = xaf(100);

        // when
        Balance balance = Balance.of(hundred);

        // then
        assertThat(balance.solde()).isEqualTo(hundred);
    }

    @Test
    void should_create_zero_balance_when_using_zero_factory() {
        // given
        String currency = "XAF";

        // when
        Balance balance = Balance.zero(currency);

        // then
        assertThat(balance.solde()).isEqualTo(xaf(0));
    }

    @Test
    void should_throw_when_amount_is_null() {
        // given
        Amount noAmount = null;

        // when
        Throwable thrown = catchThrowable(() -> Balance.of(noAmount));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_return_correct_amount_when_solde_called() {
        // given
        Balance balance = Balance.of(xaf(100));

        // when
        Amount solde = balance.solde();

        // then
        assertThat(solde).isEqualTo(xaf(100));
    }

    @Test
    void should_increase_balance_when_credited() {
        // given
        Balance balance = Balance.of(xaf(100));

        // when
        Balance result = balance.credit(xaf(50));

        // then
        assertThat(result.solde()).isEqualTo(xaf(150));
    }

    @Test
    void should_not_mutate_original_when_credited() {
        // given
        Balance balance = Balance.of(xaf(100));

        // when
        balance.credit(xaf(50));

        // then
        assertThat(balance.solde()).isEqualTo(xaf(100));
    }

    @Test
    void should_allow_credit_on_zero_balance() {
        // given
        Balance balance = Balance.zero("XAF");

        // when
        Balance result = balance.credit(xaf(100));

        // then
        assertThat(result.solde()).isEqualTo(xaf(100));
    }

    @Test
    void should_throw_when_credit_currency_mismatch() {
        // given
        Balance balance = Balance.of(xaf(100));
        Amount euros = Amount.of(BigDecimal.valueOf(50), "EUR");

        // when
        Throwable thrown = catchThrowable(() -> balance.credit(euros));

        // then
        assertThat(thrown).isInstanceOf(CurrencyMismatchException.class);
    }

    @Test
    void should_decrease_balance_when_debited() {
        // given
        Balance balance = Balance.of(xaf(100));

        // when
        Balance result = balance.debit(xaf(50));

        // then
        assertThat(result.solde()).isEqualTo(xaf(50));
    }

    @Test
    void should_allow_debit_exact_balance() {
        // given
        Balance balance = Balance.of(xaf(100));

        // when
        Balance result = balance.debit(xaf(100));

        // then
        assertThat(result.solde()).isEqualTo(xaf(0));
    }

    @Test
    void should_not_mutate_original_when_debited() {
        // given
        Balance balance = Balance.of(xaf(100));

        // when
        balance.debit(xaf(50));

        // then
        assertThat(balance.solde()).isEqualTo(xaf(100));
    }

    @Test
    void should_throw_when_debit_exceeds_balance() {
        // given
        Balance balance = Balance.of(xaf(100));

        // when
        Throwable thrown = catchThrowable(() -> balance.debit(xaf(150)));

        // then
        assertThat(thrown).isInstanceOf(InsufficientFundsException.class);
    }

    @Test
    void should_throw_when_debit_on_zero_balance() {
        // given
        Balance balance = Balance.zero("XAF");

        // when
        Throwable thrown = catchThrowable(() -> balance.debit(xaf(1)));

        // then
        assertThat(thrown).isInstanceOf(InsufficientFundsException.class);
    }
}
