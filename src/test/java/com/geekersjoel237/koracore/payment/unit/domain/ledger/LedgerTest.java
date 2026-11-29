package com.geekersjoel237.koracore.payment.unit.domain.ledger;

import com.geekersjoel237.koracore.payment.domain.enums.HoldStatus;
import com.geekersjoel237.koracore.payment.domain.model.Account;
import com.geekersjoel237.koracore.payment.domain.model.FundsHold;
import com.geekersjoel237.koracore.payment.domain.model.Ledger;
import com.geekersjoel237.koracore.payment.domain.model.Transaction;
import com.geekersjoel237.koracore.payment.domain.enums.LedgerEntryType;
import com.geekersjoel237.koracore.payment.domain.enums.PaymentMethod;
import com.geekersjoel237.koracore.payment.domain.enums.TransactionType;
import com.geekersjoel237.koracore.shared.domain.exception.CurrencyMismatchException;
import com.geekersjoel237.koracore.payment.domain.exception.InsufficientFundsException;
import com.geekersjoel237.koracore.payment.domain.exception.InvalidAccountException;
import com.geekersjoel237.koracore.payment.domain.exception.SelfTransferException;
import com.geekersjoel237.koracore.payment.domain.model.state.TransactionState;
import com.geekersjoel237.koracore.shared.domain.vo.Amount;
import com.geekersjoel237.koracore.shared.domain.vo.Id;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class LedgerTest {

    private static final Amount HUNDRED = Amount.of(BigDecimal.valueOf(100), "XAF");

    private Ledger ledger;
    private Account customerAccount;
    private Account floatAccount;
    private Account accountA;
    private Account accountB;

    @BeforeEach
    void setUp() {
        ledger          = Ledger.create(Id.generate());
        customerAccount = Account.createCustomerAccount(Id.generate(), new Id("cust-001"));
        floatAccount    = Account.createFloatAccount(Id.generate(), new Id("prov-001"));
        accountA        = Account.createCustomerAccount(Id.generate(), new Id("cust-A"));
        accountA.credit(Amount.of(BigDecimal.valueOf(200), "XAF"));
        accountB        = Account.createCustomerAccount(Id.generate(), new Id("cust-B"));
    }

    private static Amount xaf(long value) {
        return Amount.of(BigDecimal.valueOf(value), "XAF");
    }

    private Id idOf(Account account) {
        return account.snapshot().accountId();
    }

    private List<Id> accountsOf(Transaction tx, LedgerEntryType type) {
        return tx.entries().stream()
                .filter(op -> op.snapshot().type() == type)
                .map(op -> op.snapshot().accountId())
                .toList();
    }

    private Amount sumByType(Transaction tx, LedgerEntryType type) {
        return tx.entries().stream()
                .filter(op -> op.snapshot().type() == type)
                .map(op -> op.snapshot().amount())
                .reduce(Amount.of(BigDecimal.ZERO, "XAF"), Amount::add);
    }

    private boolean isDoubleEntryBalanced(Transaction tx) {
        return sumByType(tx, LedgerEntryType.DEBIT).value()
                .compareTo(sumByType(tx, LedgerEntryType.CREDIT).value()) == 0;
    }

    private static void assertAmount(long expected, Amount actual) {
        assertThat(actual.value()).isEqualByComparingTo(BigDecimal.valueOf(expected));
    }

    private Transaction initiateTransfer() {
        return ledger.initiate(accountA, accountB,
                TransactionType.P2P_TRANSFER, PaymentMethod.WALLET, HUNDRED);
    }

    private Transaction postedTransfer() {
        Transaction tx = initiateTransfer();
        ledger.post(tx, accountA, accountB);
        return tx;
    }

    private Transaction initiateCashOut() {
        return ledger.initiate(accountA, floatAccount,
                TransactionType.CASH_OUT, PaymentMethod.MOBILE_MONEY, HUNDRED);
    }

    @Test
    void should_set_the_requested_transaction_type() {
        // given
        TransactionType cashIn = TransactionType.CASH_IN;

        // when
        Transaction tx = ledger.initiate(floatAccount, customerAccount, cashIn, PaymentMethod.MOBILE_MONEY, HUNDRED);

        // then
        assertThat(tx.snapshot().type()).isEqualTo(TransactionType.CASH_IN);
    }

    @Test
    void should_set_from_and_to_ids_from_the_accounts() {
        // given
        Account from = floatAccount;
        Account to = customerAccount;

        // when
        Transaction tx = ledger.initiate(from, to, TransactionType.CASH_IN, PaymentMethod.MOBILE_MONEY, HUNDRED);

        // then
        assertThat(tx.snapshot().fromAccountId()).isEqualTo(idOf(floatAccount));
        assertThat(tx.snapshot().toAccountId()).isEqualTo(idOf(customerAccount));
    }

    @Test
    void should_start_in_initialized_state() {
        // given
        Amount amount = HUNDRED;

        // when
        Transaction tx = ledger.initiate(accountA, accountB, TransactionType.P2P_TRANSFER, PaymentMethod.WALLET, amount);

        // then
        assertThat(tx.snapshot().state()).isEqualTo(TransactionState.INITIALIZED);
    }

    @Test
    void should_generate_transaction_number_with_correct_format() {
        // given
        Amount amount = HUNDRED;

        // when
        Transaction tx = ledger.initiate(accountA, accountB, TransactionType.P2P_TRANSFER, PaymentMethod.WALLET, amount);

        // then
        assertThat(tx.snapshot().transactionNumber()).matches("TRX-\\d{8}-[A-Z0-9]{8}");
    }

    @Test
    void should_record_no_operation_at_initiate() {
        // given
        Amount amount = HUNDRED;

        // when
        Transaction tx = ledger.initiate(accountA, accountB, TransactionType.P2P_TRANSFER, PaymentMethod.WALLET, amount);

        // then
        assertThat(tx.entries())
                .describedAs("entries appear only once the provider captured; a shell carries none")
                .isEmpty();
    }

    @Test
    void should_throw_when_source_account_is_blocked() {
        // given
        Account blocked = Account.createCustomerAccount(Id.generate(), new Id("b-001"));
        blocked.block();

        // when
        Throwable thrown = catchThrowable(() -> ledger.initiate(blocked, accountB,
                TransactionType.P2P_TRANSFER, PaymentMethod.WALLET, HUNDRED));

        // then
        assertThat(thrown).isInstanceOf(InvalidAccountException.class);
    }

    @Test
    void should_throw_when_customer_account_blocked_on_cash_in() {
        // given
        Account blocked = Account.createCustomerAccount(Id.generate(), new Id("b-002"));
        blocked.block();

        // when
        Throwable thrown = catchThrowable(() -> ledger.initiate(floatAccount, blocked,
                TransactionType.CASH_IN, PaymentMethod.MOBILE_MONEY, HUNDRED));

        // then
        assertThat(thrown).isInstanceOf(InvalidAccountException.class);
    }

    @Test
    void should_throw_when_amount_is_zero() {
        // given
        Amount zero = xaf(0);

        // when
        Throwable thrown = catchThrowable(() -> ledger.initiate(accountA, accountB,
                TransactionType.P2P_TRANSFER, PaymentMethod.WALLET, zero));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_throw_when_source_customer_account_has_insufficient_funds() {
        // given
        Amount moreThanTheBalance = xaf(201);

        // when
        Throwable thrown = catchThrowable(() -> ledger.initiate(accountA, accountB,
                TransactionType.P2P_TRANSFER, PaymentMethod.WALLET, moreThanTheBalance));

        // then
        assertThat(thrown).isInstanceOf(InsufficientFundsException.class);
    }

    @Test
    void should_allow_initiate_with_the_exact_balance() {
        // given
        Amount theWholeBalance = xaf(200);

        // when
        Throwable thrown = catchThrowable(() -> ledger.initiate(accountA, accountB,
                TransactionType.P2P_TRANSFER, PaymentMethod.WALLET, theWholeBalance));

        // then
        assertThat(thrown).isNull();
    }

    @Test
    void should_refuse_to_initiate_against_reserved_funds() {
        // given
        accountA.reserve(xaf(150));

        // when
        Throwable thrown = catchThrowable(this::initiateTransfer);

        // then
        assertThat(thrown).isInstanceOf(InsufficientFundsException.class);
    }

    @Test
    void should_not_check_funds_when_the_source_is_the_float_account() {
        // given
        Amount million = xaf(1_000_000);

        // when
        Throwable thrown = catchThrowable(() -> ledger.initiate(floatAccount, customerAccount,
                TransactionType.CASH_IN, PaymentMethod.MOBILE_MONEY, million));

        // then
        assertThat(thrown)
                .describedAs("ADR-001: the float account is unbounded; its balance stays at zero")
                .isNull();
    }

    @Test
    void should_throw_currency_mismatch_when_amount_currency_differs_from_the_balance() {
        // given
        Amount euros = Amount.of(BigDecimal.valueOf(100), "EUR");

        // when
        Throwable thrown = catchThrowable(() -> ledger.initiate(accountA, accountB,
                TransactionType.P2P_TRANSFER, PaymentMethod.WALLET, euros));

        // then
        assertThat(thrown).isInstanceOf(CurrencyMismatchException.class);
    }

    @Test
    void should_check_funds_before_building_the_transaction() {
        // given
        Account empty = accountB;

        // when
        Throwable thrown = catchThrowable(() -> ledger.initiate(empty, empty,
                TransactionType.P2P_TRANSFER, PaymentMethod.WALLET, HUNDRED));

        // then
        assertThat(thrown).isInstanceOf(InsufficientFundsException.class);
    }

    @Test
    void should_refuse_self_transfer_when_funds_cover_it() {
        // given
        Account funded = accountA;

        // when
        Throwable thrown = catchThrowable(() -> ledger.initiate(funded, funded,
                TransactionType.P2P_TRANSFER, PaymentMethod.WALLET, HUNDRED));

        // then
        assertThat(thrown).isInstanceOf(SelfTransferException.class);
    }

    @Test
    void should_record_exactly_two_entries_on_post() {
        // given
        Transaction tx = initiateTransfer();

        // when
        ledger.post(tx, accountA, accountB);

        // then
        assertThat(tx.entries()).hasSize(2);
    }

    @Test
    void should_debit_the_source_and_credit_the_destination_on_post() {
        // given
        Transaction tx = initiateTransfer();

        // when
        ledger.post(tx, accountA, accountB);

        // then
        assertThat(accountsOf(tx, LedgerEntryType.DEBIT)).containsExactly(idOf(accountA));
        assertThat(accountsOf(tx, LedgerEntryType.CREDIT)).containsExactly(idOf(accountB));
        assertAmount(100, accountA.snapshot().balance().solde());
        assertAmount(100, accountB.snapshot().balance().solde());
    }

    @Test
    void should_maintain_double_entry_on_post() {
        // given
        Transaction tx = initiateTransfer();

        // when
        ledger.post(tx, accountA, accountB);

        // then
        assertThat(isDoubleEntryBalanced(tx)).isTrue();
    }

    @Test
    void should_refuse_to_post_against_reserved_funds() {
        // given
        Transaction tx = initiateTransfer();
        accountA.reserve(xaf(150));

        // when
        Throwable thrown = catchThrowable(() -> ledger.post(tx, accountA, accountB));

        // then
        assertThat(thrown).isInstanceOf(InsufficientFundsException.class);
        assertThat(tx.entries()).isEmpty();
    }

    @Test
    void should_refuse_to_post_between_accounts_that_are_not_the_parties() {
        // given
        Transaction tx = initiateTransfer();

        // when
        Throwable thrown = catchThrowable(() -> ledger.post(tx, accountB, accountA));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_hold_the_amount_on_the_source() {
        // given
        Transaction tx = initiateCashOut();

        // when
        FundsHold hold = ledger.hold(tx, accountA);

        // then
        assertThat(hold.snapshot().status()).isEqualTo(HoldStatus.ACTIVE);
        assertThat(hold.snapshot().transactionId()).isEqualTo(tx.snapshot().transactionId());
        assertThat(hold.snapshot().accountId()).isEqualTo(idOf(accountA));
        assertAmount(100, accountA.available());
        assertAmount(200, accountA.snapshot().balance().solde());
        assertThat(tx.entries()).isEmpty();
    }

    @Test
    void should_refuse_a_hold_the_available_balance_cannot_cover() {
        // given
        Transaction tx = initiateCashOut();
        accountA.reserve(xaf(150));

        // when
        Throwable thrown = catchThrowable(() -> ledger.hold(tx, accountA));

        // then
        assertThat(thrown).isInstanceOf(InsufficientFundsException.class);
    }

    @Test
    void should_refuse_a_hold_on_an_account_that_is_not_the_source() {
        // given
        Transaction tx = initiateCashOut();

        // when
        Throwable thrown = catchThrowable(() -> ledger.hold(tx, accountB));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_capture_a_hold_into_entries_and_a_debit() {
        // given
        Transaction tx = initiateCashOut();
        FundsHold hold = ledger.hold(tx, accountA);

        // when
        ledger.capture(tx, hold, accountA, floatAccount);

        // then
        assertThat(hold.snapshot().status()).isEqualTo(HoldStatus.CONSUMED);
        assertAmount(100, accountA.snapshot().balance().solde());
        assertAmount(0, accountA.snapshot().reserved());
        assertAmount(100, accountA.available());
        assertThat(tx.entries()).hasSize(2);
        assertThat(isDoubleEntryBalanced(tx)).isTrue();
    }

    @Test
    void should_refuse_to_capture_a_hold_of_another_transaction() {
        // given
        Transaction tx = initiateCashOut();
        FundsHold foreign = ledger.hold(initiateCashOut(), accountA);

        // when
        Throwable thrown = catchThrowable(() -> ledger.capture(tx, foreign, accountA, floatAccount));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_release_a_hold_back_to_the_available_balance() {
        // given
        Transaction tx = initiateCashOut();
        FundsHold hold = ledger.hold(tx, accountA);

        // when
        ledger.release(hold, accountA);

        // then
        assertThat(hold.snapshot().status()).isEqualTo(HoldStatus.RELEASED);
        assertAmount(200, accountA.available());
        assertAmount(200, accountA.snapshot().balance().solde());
        assertThat(tx.entries()).isEmpty();
    }

    @Test
    void should_expose_its_identity_in_its_snapshot() {
        // given
        Id ledgerId = Id.generate();

        // when
        Ledger created = Ledger.create(ledgerId);

        // then
        assertThat(created.snapshot().ledgerId()).isEqualTo(ledgerId);
    }

    @Test
    void should_refuse_to_release_a_hold_on_an_account_it_was_not_placed_on() {
        // given
        FundsHold hold = ledger.hold(initiateCashOut(), accountA);

        // when
        Throwable thrown = catchThrowable(() -> ledger.release(hold, accountB));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
        assertThat(hold.snapshot().status()).isEqualTo(HoldStatus.ACTIVE);
        assertAmount(100, accountA.snapshot().reserved());
    }

    @Test
    void should_write_the_mirrored_pair_on_reverse() {
        // given
        Transaction tx = postedTransfer();

        // when
        ledger.reverse(tx, accountA, accountB);

        // then
        assertThat(accountsOf(tx, LedgerEntryType.DEBIT)).containsExactly(idOf(accountA), idOf(accountB));
        assertThat(accountsOf(tx, LedgerEntryType.CREDIT)).containsExactly(idOf(accountB), idOf(accountA));
    }

    @Test
    void should_restore_both_balances_on_reverse() {
        // given
        Transaction tx = postedTransfer();

        // when
        ledger.reverse(tx, accountA, accountB);

        // then
        assertAmount(200, accountA.snapshot().balance().solde());
        assertAmount(0, accountB.snapshot().balance().solde());
    }

    @Test
    void should_append_the_compensating_pair_without_removing_the_originals() {
        // given
        Transaction tx = postedTransfer();

        // when
        ledger.reverse(tx, accountA, accountB);

        // then
        assertThat(tx.entries()).hasSize(4);
    }

    @Test
    void should_keep_double_entry_balanced_after_reverse() {
        // given
        Transaction tx = postedTransfer();

        // when
        ledger.reverse(tx, accountA, accountB);

        // then
        assertThat(isDoubleEntryBalanced(tx)).isTrue();
    }

    @Test
    void should_reverse_the_transaction_amount() {
        // given
        Transaction tx = postedTransfer();

        // when
        ledger.reverse(tx, accountA, accountB);

        // then
        assertAmount(200, sumByType(tx, LedgerEntryType.DEBIT));
        assertAmount(200, sumByType(tx, LedgerEntryType.CREDIT));
    }

    @Test
    void should_refuse_a_reversal_that_would_spend_reserved_funds() {
        // given
        Transaction tx = postedTransfer();
        accountB.reserve(xaf(50));

        // when
        Throwable thrown = catchThrowable(() -> ledger.reverse(tx, accountA, accountB));

        // then
        assertThat(thrown).isInstanceOf(InsufficientFundsException.class);
    }

    @Test
    void should_refuse_to_reverse_between_accounts_that_are_not_the_parties() {
        // given
        Transaction tx = postedTransfer();

        // when
        Throwable thrown = catchThrowable(() -> ledger.reverse(tx, accountB, accountA));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }
}
