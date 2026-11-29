package com.geekersjoel237.koracore.payment.unit.domain.account;

import com.geekersjoel237.koracore.payment.domain.model.Account;
import com.geekersjoel237.koracore.payment.domain.vo.AccountType;
import com.geekersjoel237.koracore.payment.domain.enums.ResourceType;
import com.geekersjoel237.koracore.payment.domain.exception.InsufficientFundsException;
import com.geekersjoel237.koracore.payment.domain.exception.InvalidAccountException;
import com.geekersjoel237.koracore.shared.domain.vo.Amount;
import com.geekersjoel237.koracore.shared.domain.vo.Id;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class AccountTest {

    private static final Id CUSTOMER_ID = new Id("cust-001");
    private static final Id PROVIDER_ID = new Id("prov-001");

    private static Amount xaf(long value) {
        return Amount.of(BigDecimal.valueOf(value), "XAF");
    }

    private static Account aWallet() {
        return Account.createCustomerAccount(Id.generate(), CUSTOMER_ID);
    }

    private static Account theFloat() {
        return Account.createFloatAccount(Id.generate(), PROVIDER_ID);
    }

    private static Account walletWith(long balance) {
        Account wallet = aWallet();
        wallet.credit(xaf(balance));
        return wallet;
    }

    private static void assertAmount(long expected, Amount actual) {
        assertThat(actual.value()).isEqualByComparingTo(BigDecimal.valueOf(expected));
    }

    @Test
    void should_create_customer_account_with_zero_balance() {
        // given
        Id owner = CUSTOMER_ID;

        // when
        Account account = Account.createCustomerAccount(Id.generate(), owner);

        // then
        assertThat(account.snapshot().balance().solde()).isEqualTo(xaf(0));
    }

    @Test
    void should_create_float_account_with_zero_balance() {
        // given
        Id provider = PROVIDER_ID;

        // when
        Account account = Account.createFloatAccount(Id.generate(), provider);

        // then
        assertThat(account.snapshot().balance().solde()).isEqualTo(xaf(0));
    }

    @Test
    void should_create_customer_account_with_valid_account_type() {
        // given
        Id owner = CUSTOMER_ID;

        // when
        Account account = Account.createCustomerAccount(Id.generate(), owner);

        // then
        assertThat(account.snapshot().accountType().resourceId()).isEqualTo(CUSTOMER_ID);
        assertThat(account.snapshot().accountType().resourceType()).isEqualTo(ResourceType.CUSTOMER_ACCOUNT);
    }

    @Test
    void should_create_float_account_with_valid_account_type() {
        // given
        Id provider = PROVIDER_ID;

        // when
        Account account = Account.createFloatAccount(Id.generate(), provider);

        // then
        assertThat(account.snapshot().accountType().resourceId()).isEqualTo(PROVIDER_ID);
        assertThat(account.snapshot().accountType().resourceType()).isEqualTo(ResourceType.FLOAT_ACCOUNT);
    }

    @Test
    void should_refuse_an_account_without_an_owner() {
        // given
        Id noOwner = null;

        // when
        Throwable customer = catchThrowable(() -> Account.createCustomerAccount(Id.generate(), noOwner));
        Throwable floatAccount = catchThrowable(() -> Account.createFloatAccount(Id.generate(), noOwner));

        // then
        assertThat(customer).isInstanceOf(IllegalArgumentException.class);
        assertThat(floatAccount).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_refuse_an_account_type_without_its_kind() {
        // given
        ResourceType noKind = null;

        // when
        Throwable thrown = catchThrowable(() -> new AccountType(CUSTOMER_ID, noKind));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_generate_account_number_with_correct_format() {
        // given
        Id accountId = Id.generate();

        // when
        Account account = Account.createCustomerAccount(accountId, CUSTOMER_ID);

        // then
        assertThat(account.snapshot().accountNumber()).matches("ACC-\\d{8}-[A-Z0-9]{8}");
    }

    @Test
    void should_generate_account_number_using_last_8_hex_chars_of_id() {
        // given
        Id id = new Id("550e8400-e29b-41d4-a716-446655440000");

        // when
        Account account = Account.createCustomerAccount(id, CUSTOMER_ID);

        // then
        assertThat(account.snapshot().accountNumber()).endsWith("-55440000");
    }

    @Test
    void should_be_active_by_default() {
        // given
        Id owner = CUSTOMER_ID;

        // when
        Account account = Account.createCustomerAccount(Id.generate(), owner);

        // then
        assertThat(account.isActive()).isTrue();
    }

    @Test
    void should_be_blocked_after_block_called() {
        // given
        Account account = aWallet();

        // when
        account.block();

        // then
        assertThat(account.isBlocked()).isTrue();
    }

    @Test
    void should_not_be_active_when_blocked() {
        // given
        Account account = aWallet();

        // when
        account.block();

        // then
        assertThat(account.isActive()).isFalse();
    }

    @Test
    void should_increase_balance_when_credited() {
        // given
        Account account = aWallet();

        // when
        account.credit(xaf(100));

        // then
        assertThat(account.snapshot().balance().solde()).isEqualTo(xaf(100));
    }

    @Test
    void should_allow_multiple_credits() {
        // given
        Account account = aWallet();

        // when
        account.credit(xaf(100));
        account.credit(xaf(50));

        // then
        assertThat(account.snapshot().balance().solde()).isEqualTo(xaf(150));
    }

    @Test
    void should_decrease_balance_when_customer_account_debited() {
        // given
        Account account = walletWith(100);

        // when
        account.debit(xaf(40));

        // then
        assertThat(account.snapshot().balance().solde()).isEqualTo(xaf(60));
    }

    @Test
    void should_throw_when_customer_account_balance_insufficient() {
        // given
        Account account = aWallet();

        // when
        Throwable thrown = catchThrowable(() -> account.debit(xaf(100)));

        // then
        assertThat(thrown).isInstanceOf(InsufficientFundsException.class);
    }

    @Test
    void should_not_throw_when_float_account_debited_without_sufficient_balance() {
        // given
        Account floatAccount = theFloat();

        // when
        Throwable thrown = catchThrowable(() -> floatAccount.debit(xaf(100)));

        // then
        assertThat(thrown).isNull();
    }

    @Test
    void should_not_track_balance_for_float_account_debit() {
        // given
        Account floatAccount = theFloat();

        // when
        floatAccount.debit(xaf(1_000_000));

        // then
        assertThat(floatAccount.snapshot().balance().solde())
                .describedAs("the float account balance is never decremented")
                .isEqualTo(xaf(0));
    }

    @Test
    void should_reconstruct_account_from_snapshot_without_validation() {
        // given
        Account original = aWallet();

        // when
        Account rebuilt = Account.createFromSnapshot(original.snapshot());

        // then
        assertThat(rebuilt.snapshot().accountId()).isEqualTo(original.snapshot().accountId());
    }

    @Test
    void should_reconstruct_blocked_account_from_snapshot() {
        // given
        Account account = aWallet();
        account.block();

        // when
        Account rebuilt = Account.createFromSnapshot(account.snapshot());

        // then
        assertThat(rebuilt.snapshot().isBlocked()).isTrue();
    }

    @Test
    void should_make_the_whole_balance_available_when_nothing_is_reserved() {
        // given
        Account wallet = walletWith(1000);

        // when
        Amount available = wallet.available();

        // then
        assertAmount(1000, available);
    }

    @Test
    void should_take_a_reservation_out_of_the_available_balance_only() {
        // given
        Account wallet = walletWith(1000);

        // when
        wallet.reserve(xaf(300));

        // then
        assertAmount(700, wallet.available());
        assertAmount(1000, wallet.snapshot().balance().solde());
    }

    @Test
    void should_refuse_to_reserve_more_than_is_available() {
        // given
        Account wallet = walletWith(1000);
        wallet.reserve(xaf(800));

        // when
        Throwable thrown = catchThrowable(() -> wallet.reserve(xaf(300)));

        // then
        assertThat(thrown).isInstanceOf(InsufficientFundsException.class);
    }

    @Test
    void should_refuse_a_debit_that_would_spend_reserved_funds() {
        // given
        Account wallet = walletWith(1000);
        wallet.reserve(xaf(800));

        // when
        Throwable thrown = catchThrowable(() -> wallet.debit(xaf(300)));

        // then
        assertThat(thrown).isInstanceOf(InsufficientFundsException.class);
    }

    @Test
    void should_give_a_released_reservation_back_to_the_available_balance() {
        // given
        Account wallet = walletWith(1000);
        wallet.reserve(xaf(300));

        // when
        wallet.release(xaf(300));

        // then
        assertAmount(1000, wallet.available());
    }

    @Test
    void should_turn_a_reservation_into_a_debit_without_moving_the_available_balance() {
        // given
        Account wallet = walletWith(1000);
        wallet.reserve(xaf(300));

        // when
        wallet.debitReserved(xaf(300));

        // then
        assertAmount(700, wallet.snapshot().balance().solde());
        assertAmount(0, wallet.snapshot().reserved());
        assertAmount(700, wallet.available());
    }

    @Test
    void should_refuse_to_settle_more_than_is_reserved() {
        // given
        Account wallet = walletWith(1000);
        wallet.reserve(xaf(300));

        // when
        Throwable release = catchThrowable(() -> wallet.release(xaf(400)));
        Throwable debitReserved = catchThrowable(() -> wallet.debitReserved(xaf(400)));

        // then
        assertThat(release).isInstanceOf(IllegalStateException.class);
        assertThat(debitReserved).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void should_refuse_a_reservation_on_the_float_account() {
        // given
        Account floatAccount = theFloat();

        // when
        Throwable thrown = catchThrowable(() -> floatAccount.reserve(xaf(100)));

        // then
        assertThat(thrown).isInstanceOf(InvalidAccountException.class);
    }

    @Test
    void should_not_track_balance_for_float_account_credit() {
        // given
        Account floatAccount = theFloat();

        // when
        floatAccount.credit(xaf(500));

        // then
        assertAmount(0, floatAccount.snapshot().balance().solde());
    }

    @Test
    void should_keep_the_reserved_amount_through_a_snapshot() {
        // given
        Account wallet = walletWith(1000);
        wallet.reserve(xaf(300));

        // when
        Account rebuilt = Account.createFromSnapshot(wallet.snapshot());

        // then
        assertAmount(700, rebuilt.available());
    }
}
