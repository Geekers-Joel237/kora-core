package com.geekersjoel237.koracore.payment.integration.persistence;

import com.geekersjoel237.koracore.payment.adapters.out.persistence.JpaAccountRepository;
import com.geekersjoel237.koracore.payment.domain.enums.ResourceType;
import com.geekersjoel237.koracore.payment.domain.model.Account;
import com.geekersjoel237.koracore.shared.domain.vo.Amount;
import com.geekersjoel237.koracore.shared.domain.vo.Id;
import com.geekersjoel237.koracore.payment.adapters.out.persistence.entities.AccountEntity;
import com.geekersjoel237.koracore.payment.adapters.out.persistence.repository.SpringDataAccountRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.util.Optional;
import com.geekersjoel237.koracore.shared.integration.persistence.AbstractRepositoryTest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;


class AccountRepositoryTest extends AbstractRepositoryTest {

    @Autowired
    private JpaAccountRepository repository;

    @Autowired
    private SpringDataAccountRepository jpaRepository;

    @Test
    void should_persist_and_return_intact_when_saving_customer_account() {
        // given
        Id accountId = Id.generate();
        Id customerId = Id.generate();
        Account account = Account.createCustomerAccount(accountId, customerId);
        account.credit(new Amount(new BigDecimal("100.00"), "XAF"));

        // when
        repository.save(account);

        // then
        Optional<Account> found = repository.findById(accountId);
        assertThat(found).isPresent();
        assertThat(found.get().snapshot().accountId()).isEqualTo(accountId);
        assertThat(found.get().snapshot().accountType().resourceId()).isEqualTo(customerId);
        assertThat(found.get().snapshot().balance().solde().value()).isEqualByComparingTo("100.00");
    }

    @Test
    void should_persist_with_correct_resource_id_when_saving_float_account() {
        // given
        Id accountId = Id.generate();
        Id providerId = Id.generate();
        Account account = Account.createFloatAccount(accountId, providerId);

        // when
        repository.save(account);

        // then
        Optional<Account> found = repository.findById(accountId);
        assertThat(found).isPresent();
        assertThat(found.get().snapshot().accountType().resourceId()).isEqualTo(providerId);
    }

    @Test
    void should_return_empty_when_account_not_found() {
        // given
        Id unknown = Id.generate();

        // when
        Optional<Account> found = repository.findById(unknown);

        // then
        assertThat(found).isEmpty();
    }

    @Test
    void should_return_customer_account_when_finding_by_customer_id() {
        // given
        Id accountId = Id.generate();
        Id customerId = Id.generate();
        Account account = Account.createCustomerAccount(accountId, customerId);
        repository.save(account);

        // when
        Optional<Account> found = repository.findByCustomerId(customerId);

        // then
        assertThat(found).isPresent();
        assertThat(found.get().snapshot().accountId()).isEqualTo(accountId);
    }

    @Test
    void should_return_float_account_when_finding_by_provider_id() {
        // given
        Id accountId = Id.generate();
        Id providerId = Id.generate();
        Account account = Account.createFloatAccount(accountId, providerId);
        repository.save(account);

        // when
        Optional<Account> found = repository.findFloatByProviderId(providerId);

        // then
        assertThat(found).isPresent();
        assertThat(found.get().snapshot().accountId()).isEqualTo(accountId);
    }

    @Test
    void should_throw_data_integrity_violation_exception_when_account_number_is_duplicated() {
        // given
        Id accountId1 = Id.generate();
        Id customerId1 = Id.generate();
        Account account1 = Account.createCustomerAccount(accountId1, customerId1);
        repository.save(account1);

        AccountEntity duplicate = new AccountEntity();
        duplicate.setId("fake-id");
        duplicate.setAccountNumber(account1.snapshot().accountNumber());
        duplicate.setResourceType(ResourceType.CUSTOMER_ACCOUNT);
        duplicate.setResourceId("fake-res");
        duplicate.setBalanceAmount(BigDecimal.ZERO);
        duplicate.setBalanceCurrency("XAF");
        duplicate.setBlocked(false);

        // when
        Throwable thrown = catchThrowable(() -> jpaRepository.saveAndFlush(duplicate));

        // then
        assertThat(thrown)
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void should_throw_data_integrity_violation_exception_when_two_accounts_have_same_customer_id() {
        // given
        Id accountId1 = Id.generate();
        Id customerId = Id.generate();
        Account account1 = Account.createCustomerAccount(accountId1, customerId);
        repository.save(account1);
        AccountEntity duplicate = new AccountEntity();
        duplicate.setId(Id.generate().value());
        duplicate.setAccountNumber("ACC-DUPLICATE-" + Id.generate().value().substring(0, 4));
        duplicate.setResourceType(ResourceType.CUSTOMER_ACCOUNT);
        duplicate.setResourceId(customerId.value());
        duplicate.setBalanceAmount(BigDecimal.ZERO);
        duplicate.setBalanceCurrency("XAF");
        duplicate.setBlocked(false);

        // when
        Throwable thrown = catchThrowable(() -> jpaRepository.saveAndFlush(duplicate));

        // then
        assertThat(thrown)
                .describedAs("the flush makes the unique constraint fire inside the test transaction")
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void should_preserve_amount_precision_when_persisting_balance() {
        // given
        Id accountId = Id.generate();
        Account account = Account.createCustomerAccount(accountId, Id.generate());
        BigDecimal sum = new BigDecimal("0.1").add(new BigDecimal("0.2"));
        BigDecimal large = new BigDecimal("999999999.99");

        // when
        account.credit(new Amount(sum, "XAF"));
        repository.save(account);
        BigDecimal afterTheFraction = repository.findById(accountId).orElseThrow().snapshot().balance().solde().value();
        account.credit(new Amount(large, "XAF"));
        repository.save(account);
        BigDecimal afterTheLargeAmount = repository.findById(accountId).orElseThrow().snapshot().balance().solde().value();

        // then
        assertThat(afterTheFraction).isEqualByComparingTo("0.3");
        assertThat(afterTheLargeAmount).isEqualByComparingTo(sum.add(large));
    }
}