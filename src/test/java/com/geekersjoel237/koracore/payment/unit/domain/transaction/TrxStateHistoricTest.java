package com.geekersjoel237.koracore.payment.unit.domain.transaction;

import com.geekersjoel237.koracore.payment.domain.model.TrxStateHistoric;
import com.geekersjoel237.koracore.payment.domain.enums.TriggerSource;
import com.geekersjoel237.koracore.payment.domain.model.state.TransactionState;
import com.geekersjoel237.koracore.shared.domain.vo.Id;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class TrxStateHistoricTest {

    private static final Id TX_ID = new Id("tx-001");

    private static TrxStateHistoric operatorReversal(String notes) {
        return TrxStateHistoric.of(
                TX_ID,
                TransactionState.AUTHORIZED, TransactionState.REVERSED,
                TriggerSource.OPERATOR_ACTION,
                new Id("corr-001"), "prov-ref-001", new Id("operator-42"),
                notes);
    }

    @Test
    void should_record_a_bare_transition() {
        // given
        TransactionState from = TransactionState.INITIALIZED;

        // when
        Throwable thrown = catchThrowable(() -> TrxStateHistoric.of(TX_ID, from, TransactionState.AUTHORIZED));

        // then
        assertThat(thrown).isNull();
    }

    @Test
    void should_record_an_operator_action_with_notes() {
        // given
        String notes = "Reversal approved by compliance team";

        // when
        Throwable thrown = catchThrowable(() -> operatorReversal(notes));

        // then
        assertThat(thrown).isNull();
    }

    @Test
    void should_refuse_an_operator_action_without_notes() {
        // given
        String notes = null;

        // when
        Throwable thrown = catchThrowable(() -> operatorReversal(notes));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_refuse_an_operator_action_with_blank_notes() {
        // given
        String notes = "   ";

        // when
        Throwable thrown = catchThrowable(() -> operatorReversal(notes));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_record_a_user_action_without_notes() {
        // given
        TriggerSource user = TriggerSource.USER_ACTION;

        // when
        Throwable thrown = catchThrowable(() -> TrxStateHistoric.of(
                TX_ID,
                TransactionState.INITIALIZED, TransactionState.AUTHORIZED,
                user,
                new Id("corr-002"), null, new Id("user-99"),
                null));

        // then
        assertThat(thrown).isNull();
    }

    @Test
    void should_carry_every_field_in_its_snapshot() {
        // given
        TrxStateHistoric historic = TrxStateHistoric.of(
                TX_ID,
                TransactionState.CAPTURED, TransactionState.SETTLEMENT_PENDING,
                TriggerSource.PROVIDER_CALLBACK,
                new Id("corr-abc"), "prov-xyz", new Id("actor-1"),
                "Settlement triggered by callback");

        // when
        TrxStateHistoric.Snapshot snap = historic.snapshot();

        // then
        assertThat(snap.id()).isNotNull();
        assertThat(snap.transactionId()).isEqualTo(TX_ID.value());
        assertThat(snap.oldState()).isEqualTo("CAPTURED");
        assertThat(snap.newState()).isEqualTo("SETTLEMENT_PENDING");
        assertThat(snap.occurredAt()).isNotNull();
        assertThat(snap.triggeredBy()).isEqualTo(TriggerSource.PROVIDER_CALLBACK);
        assertThat(snap.correlationId()).isEqualTo("corr-abc");
        assertThat(snap.providerRef()).isEqualTo("prov-xyz");
        assertThat(snap.actorId()).isEqualTo("actor-1");
        assertThat(snap.notes()).isEqualTo("Settlement triggered by callback");
    }

    @Test
    void should_leave_the_enriched_fields_empty_for_a_bare_transition() {
        // given
        TrxStateHistoric historic = TrxStateHistoric.of(
                TX_ID, TransactionState.INITIALIZED, TransactionState.AUTHORIZED);

        // when
        TrxStateHistoric.Snapshot snap = historic.snapshot();

        // then
        assertThat(snap.triggeredBy()).isNull();
        assertThat(snap.correlationId()).isNull();
        assertThat(snap.providerRef()).isNull();
        assertThat(snap.actorId()).isNull();
        assertThat(snap.notes()).isNull();
    }

    @Test
    void should_name_its_row_its_transaction_its_new_state_and_its_instant() {
        // given
        java.time.Instant now = java.time.Instant.now();

        // when
        Throwable noRow = catchThrowable(() -> new TrxStateHistoric(
                null, TX_ID, null, TransactionState.INITIALIZED, now, null, null, null, null, null));
        Throwable noTransaction = catchThrowable(() -> new TrxStateHistoric(
                Id.generate(), null, null, TransactionState.INITIALIZED, now, null, null, null, null, null));
        Throwable noNewState = catchThrowable(() -> new TrxStateHistoric(
                Id.generate(), TX_ID, null, null, now, null, null, null, null, null));
        Throwable noInstant = catchThrowable(() -> new TrxStateHistoric(
                Id.generate(), TX_ID, null, TransactionState.INITIALIZED, null, null, null, null, null, null));

        // then
        assertThat(java.util.List.of(noRow, noTransaction, noNewState, noInstant))
                .allSatisfy(thrown -> assertThat(thrown).isInstanceOf(IllegalArgumentException.class));
    }
}
