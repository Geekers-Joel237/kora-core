package com.geekersjoel237.koracore.payment.unit.domain.transaction;

import com.geekersjoel237.koracore.payment.domain.model.LedgerEntry;
import com.geekersjoel237.koracore.payment.domain.model.Transaction;
import com.geekersjoel237.koracore.payment.domain.enums.LedgerEntryType;
import com.geekersjoel237.koracore.payment.domain.enums.PaymentMethod;
import com.geekersjoel237.koracore.payment.domain.enums.TransactionType;
import com.geekersjoel237.koracore.payment.domain.exception.InvalidStateTransitionException;
import com.geekersjoel237.koracore.payment.domain.exception.SelfTransferException;
import com.geekersjoel237.koracore.payment.domain.model.state.TransactionState;
import com.geekersjoel237.koracore.shared.domain.vo.Amount;
import com.geekersjoel237.koracore.shared.domain.vo.Id;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class TransactionTest {

    private static final Amount AMT = Amount.of(BigDecimal.valueOf(100), "XAF");

    private Transaction createTestTransaction() {
        return Transaction.create(
                Id.generate(),
                new Id("from-001"), new Id("to-001"),
                TransactionType.CASH_IN, PaymentMethod.MOBILE_MONEY, AMT
        );
    }

    private Transaction settled() {
        Transaction tx = createTestTransaction();
        tx.authorize();
        tx.capture();
        tx.pendSettlement();
        tx.settle();
        return tx;
    }

    private LedgerEntry testOperation() {
        return LedgerEntry.create(Id.generate(), LedgerEntryType.DEBIT, AMT, new Id("acc-001"));
    }

    private static Throwable creating(Id transactionId, Id from, Id to, Amount amount) {
        return catchThrowable(() -> Transaction.create(transactionId, from, to,
                TransactionType.CASH_IN, PaymentMethod.MOBILE_MONEY, amount));
    }

    @Test
    void should_create_transaction_with_initialized_state() {
        // given
        Amount amount = AMT;

        // when
        Transaction tx = Transaction.create(Id.generate(), new Id("from-001"), new Id("to-001"),
                TransactionType.CASH_IN, PaymentMethod.MOBILE_MONEY, amount);

        // then
        assertThat(tx.snapshot().state()).isEqualTo(TransactionState.INITIALIZED);
    }

    @Test
    void should_create_transaction_with_empty_operations() {
        // given
        Amount amount = AMT;

        // when
        Transaction tx = Transaction.create(Id.generate(), new Id("from-001"), new Id("to-001"),
                TransactionType.CASH_IN, PaymentMethod.MOBILE_MONEY, amount);

        // then
        assertThat(tx.entries()).isEmpty();
    }

    @Test
    void should_record_initial_historic_state_on_creation() {
        // given
        Amount amount = AMT;

        // when
        Transaction tx = Transaction.create(Id.generate(), new Id("from-001"), new Id("to-001"),
                TransactionType.CASH_IN, PaymentMethod.MOBILE_MONEY, amount);

        // then
        assertThat(tx.snapshot().history()).hasSize(1);
        assertThat(tx.snapshot().history().getFirst().newState()).isEqualTo(TransactionState.INITIALIZED);
    }

    @Test
    void should_store_from_and_to_ids_correctly() {
        // given
        Id from = new Id("from-001");
        Id to = new Id("to-001");

        // when
        Transaction tx = Transaction.create(Id.generate(), from, to,
                TransactionType.CASH_IN, PaymentMethod.MOBILE_MONEY, AMT);

        // then
        assertThat(tx.snapshot().fromAccountId()).isEqualTo(from);
        assertThat(tx.snapshot().toAccountId()).isEqualTo(to);
    }

    @Test
    void should_throw_self_transfer_exception_when_from_and_to_are_identical() {
        // given
        Id sameId = Id.generate();

        // when
        Throwable thrown = catchThrowable(() -> Transaction.create(Id.generate(), sameId, sameId,
                TransactionType.P2P_TRANSFER, PaymentMethod.MOBILE_MONEY, AMT));

        // then
        assertThat(thrown).isInstanceOf(SelfTransferException.class);
    }

    @Test
    void should_return_unmodifiable_operations_list() {
        // given
        Transaction tx = createTestTransaction();

        // when
        Throwable thrown = catchThrowable(() -> tx.entries().add(testOperation()));

        // then
        assertThat(thrown).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void should_add_two_operations_on_record_double_entry() {
        // given
        Transaction tx = createTestTransaction();

        // when
        tx.recordDoubleEntry(AMT, new Id("debit-acc"), new Id("credit-acc"));

        // then
        assertThat(tx.entries()).hasSize(2);
    }

    @Test
    void should_have_one_debit_and_one_credit_after_record_double_entry() {
        // given
        Transaction tx = createTestTransaction();

        // when
        tx.recordDoubleEntry(AMT, new Id("debit-acc"), new Id("credit-acc"));

        // then
        assertThat(tx.entries())
                .extracting(entry -> entry.snapshot().type())
                .containsExactlyInAnyOrder(LedgerEntryType.DEBIT, LedgerEntryType.CREDIT);
    }

    @Test
    void should_not_throw_when_double_entry_is_balanced() {
        // given
        Transaction tx = createTestTransaction();

        // when
        Throwable thrown = catchThrowable(() -> tx.recordDoubleEntry(AMT, new Id("from"), new Id("to")));

        // then
        assertThat(thrown).isNull();
    }

    @Test
    void should_refuse_to_write_on_top_of_an_unbalanced_ledger() {
        // given
        Transaction original = createTestTransaction();
        Transaction corrupted = Transaction.createFromSnapshot(
                original.snapshot(), java.util.List.of(testOperation()), original.history());

        // when
        Throwable refused = catchThrowable(() -> corrupted.recordDoubleEntry(AMT, new Id("from"), new Id("to")));

        // then
        assertThat(refused)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Double-entry invariant violated");
    }

    @Test
    void should_transition_to_authorized_from_initialized() {
        // given
        Transaction tx = createTestTransaction();

        // when
        tx.authorize();

        // then
        assertThat(tx.snapshot().state()).isEqualTo(TransactionState.AUTHORIZED);
    }

    @Test
    void should_transition_to_completed_through_full_lifecycle() {
        // given
        Transaction tx = settled();

        // when
        tx.markCompleted();

        // then
        assertThat(tx.snapshot().state()).isEqualTo(TransactionState.COMPLETED);
    }

    @Test
    void should_transition_to_failed_from_authorized() {
        // given
        Transaction tx = createTestTransaction();
        tx.authorize();

        // when
        tx.markFailed();

        // then
        assertThat(tx.snapshot().state()).isEqualTo(TransactionState.FAILED);
    }

    @Test
    void should_mark_an_authorized_transaction_unknown_and_record_the_transition() {
        // given
        Transaction tx = createTestTransaction();
        tx.authorize();

        // when
        tx.markUnknown();

        // then
        assertThat(tx.snapshot().state()).isEqualTo(TransactionState.UNKNOWN);
        assertThat(tx.history().getLast().snapshot().newState()).isEqualTo(TransactionState.UNKNOWN.name());
    }

    @Test
    void should_record_historic_state_on_each_transition() {
        // given
        Transaction tx = settled();

        // when
        tx.markCompleted();

        // then
        assertThat(tx.snapshot().history()).isNotEmpty();
        assertThat(tx.snapshot().history().getLast().newState()).isEqualTo(TransactionState.COMPLETED);
    }

    @Test
    void should_throw_when_transition_is_invalid() {
        // given
        Transaction tx = createTestTransaction();

        // when
        Throwable thrown = catchThrowable(tx::markCompleted);

        // then
        assertThat(thrown).isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void should_throw_when_transitioning_from_terminal_state() {
        // given
        Transaction tx = settled();
        tx.markCompleted();

        // when
        Throwable thrown = catchThrowable(tx::markFailed);

        // then
        assertThat(thrown).isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void should_transition_to_authorization_failed_from_authorized() {
        // given
        Transaction tx = createTestTransaction();
        tx.authorize();

        // when
        tx.failAuthorization();

        // then
        assertThat(tx.snapshot().state()).isEqualTo(TransactionState.AUTHORIZATION_FAILED);
        assertThat(tx.snapshot().state().isTerminal()).isTrue();
    }

    @Test
    void should_transition_to_capture_failed_from_captured() {
        // given
        Transaction tx = createTestTransaction();
        tx.authorize();
        tx.capture();

        // when
        tx.failCapture();

        // then
        assertThat(tx.snapshot().state()).isEqualTo(TransactionState.CAPTURE_FAILED);
        assertThat(tx.snapshot().state().isTerminal()).isTrue();
    }

    @Test
    void should_transition_to_settlement_failed_from_settlement_pending() {
        // given
        Transaction tx = createTestTransaction();
        tx.authorize();
        tx.capture();
        tx.pendSettlement();

        // when
        tx.failSettlement();

        // then
        assertThat(tx.snapshot().state()).isEqualTo(TransactionState.SETTLEMENT_FAILED);
        assertThat(tx.snapshot().state().isTerminal()).isTrue();
    }

    @Test
    void should_transition_to_reversed_from_authorized() {
        // given
        Transaction tx = createTestTransaction();
        tx.authorize();

        // when
        tx.reverse();

        // then
        assertThat(tx.snapshot().state()).isEqualTo(TransactionState.REVERSED);
        assertThat(tx.snapshot().state().isTerminal()).isTrue();
    }

    @Test
    void should_transition_to_reversed_from_captured() {
        // given
        Transaction tx = createTestTransaction();
        tx.authorize();
        tx.capture();

        // when
        tx.reverse();

        // then
        assertThat(tx.snapshot().state()).isEqualTo(TransactionState.REVERSED);
    }

    @Test
    void should_transition_to_reversed_from_settled() {
        // given
        Transaction tx = settled();

        // when
        tx.reverse();

        // then
        assertThat(tx.snapshot().state()).isEqualTo(TransactionState.REVERSED);
    }

    @Test
    void should_transition_to_reversed_from_completed() {
        // given
        Transaction tx = settled();
        tx.markCompleted();

        // when
        tx.reverse();

        // then
        assertThat(tx.snapshot().state()).isEqualTo(TransactionState.REVERSED);
    }

    @Test
    void should_throw_when_reversing_already_reversed_transaction() {
        // given
        Transaction tx = createTestTransaction();
        tx.authorize();
        tx.reverse();

        // when
        Throwable thrown = catchThrowable(tx::reverse);

        // then
        assertThat(thrown).isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void should_record_history_on_failure_transition() {
        // given
        Transaction tx = createTestTransaction();
        tx.authorize();

        // when
        tx.failAuthorization();

        // then
        var last = tx.snapshot().history().getLast().snapshot();
        assertThat(last.oldState()).isEqualTo("AUTHORIZED");
        assertThat(last.newState()).isEqualTo("AUTHORIZATION_FAILED");
    }

    @Test
    void should_throw_when_transaction_id_is_null() {
        // given
        Id noId = null;

        // when
        Throwable thrown = creating(noId, new Id("from"), new Id("to"), AMT);

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_throw_when_from_id_is_null() {
        // given
        Id noFrom = null;

        // when
        Throwable thrown = creating(Id.generate(), noFrom, new Id("to"), AMT);

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_throw_when_to_id_is_null() {
        // given
        Id noTo = null;

        // when
        Throwable thrown = creating(Id.generate(), new Id("from"), noTo, AMT);

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_throw_when_amount_is_null() {
        // given
        Amount noAmount = null;

        // when
        Throwable thrown = creating(Id.generate(), new Id("from"), new Id("to"), noAmount);

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }
}
