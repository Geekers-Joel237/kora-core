package com.geekersjoel237.koracore.payment.unit.domain.hold;

import com.geekersjoel237.koracore.payment.domain.enums.HoldStatus;
import com.geekersjoel237.koracore.payment.domain.exception.HoldNotActiveException;
import com.geekersjoel237.koracore.payment.domain.model.FundsHold;
import com.geekersjoel237.koracore.shared.domain.vo.Amount;
import com.geekersjoel237.koracore.shared.domain.vo.Id;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class FundsHoldTest {

    private static final Id TX = new Id("tx-001");
    private static final Id WALLET = new Id("wallet-001");
    private static final Amount AMOUNT = Amount.of(BigDecimal.valueOf(5000), "XAF");

    private static FundsHold placed() {
        return FundsHold.place(TX, WALLET, AMOUNT);
    }

    @Test
    void should_be_active_and_unresolved_when_new() {
        // given
        Amount amount = AMOUNT;

        // when
        FundsHold.Snapshot snapshot = FundsHold.place(TX, WALLET, amount).snapshot();

        // then
        assertThat(snapshot.status()).isEqualTo(HoldStatus.ACTIVE);
        assertThat(snapshot.transactionId()).isEqualTo(TX);
        assertThat(snapshot.accountId()).isEqualTo(WALLET);
        assertThat(snapshot.amount()).isEqualTo(AMOUNT);
        assertThat(snapshot.resolvedAt()).isNull();
    }

    @Test
    void should_hold_a_positive_amount_only() {
        // given
        Amount zero = Amount.of(BigDecimal.ZERO, "XAF");

        // when
        Throwable fromZero = catchThrowable(() -> FundsHold.place(TX, WALLET, zero));
        Throwable fromNull = catchThrowable(() -> FundsHold.place(TX, WALLET, null));

        // then
        assertThat(fromZero).isInstanceOf(IllegalArgumentException.class);
        assertThat(fromNull).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_resolve_the_hold_when_consumed() {
        // given
        FundsHold hold = placed();

        // when
        hold.consume();

        // then
        assertThat(hold.snapshot().status()).isEqualTo(HoldStatus.CONSUMED);
        assertThat(hold.snapshot().resolvedAt()).isNotNull();
    }

    @Test
    void should_resolve_the_hold_when_released() {
        // given
        FundsHold hold = placed();

        // when
        hold.release();

        // then
        assertThat(hold.snapshot().status()).isEqualTo(HoldStatus.RELEASED);
        assertThat(hold.snapshot().resolvedAt()).isNotNull();
    }

    @Test
    void should_not_release_a_consumed_hold() {
        // given
        FundsHold hold = placed();
        hold.consume();

        // when
        Throwable thrown = catchThrowable(hold::release);

        // then
        assertThat(thrown).isInstanceOf(HoldNotActiveException.class);
    }

    @Test
    void should_not_consume_a_released_hold() {
        // given
        FundsHold hold = placed();
        hold.release();

        // when
        Throwable thrown = catchThrowable(hold::consume);

        // then
        assertThat(thrown).isInstanceOf(HoldNotActiveException.class);
    }

    @Test
    void should_round_trip_through_its_snapshot() {
        // given
        FundsHold hold = placed();
        hold.consume();

        // when
        FundsHold rebuilt = FundsHold.createFromSnapshot(hold.snapshot());

        // then
        assertThat(rebuilt.snapshot()).isEqualTo(hold.snapshot());
    }
}
