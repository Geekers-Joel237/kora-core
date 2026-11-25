package com.geekersjoel237.koracore.payment.integration.persistence;

import com.geekersjoel237.koracore.payment.adapters.out.persistence.JpaAccountRepository;
import com.geekersjoel237.koracore.payment.domain.model.Account;
import com.geekersjoel237.koracore.shared.domain.vo.Amount;
import com.geekersjoel237.koracore.shared.domain.vo.Id;
import com.geekersjoel237.koracore.payment.adapters.out.persistence.entities.AccountEntity;
import com.geekersjoel237.koracore.payment.adapters.out.persistence.repository.SpringDataAccountRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import com.geekersjoel237.koracore.shared.integration.persistence.AbstractRepositoryTest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class AccountVersioningTest extends AbstractRepositoryTest {

    @Autowired
    private JpaAccountRepository repository;

    @Autowired
    private SpringDataAccountRepository jpaRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void should_increment_the_version_on_each_update() {
        // given
        Id accountId = Id.generate();
        Account account = Account.createCustomerAccount(accountId, Id.generate());
        List<Long> versions = new ArrayList<>();

        // when
        repository.save(account);
        jpaRepository.flush();
        versions.add(jpaRepository.findById(accountId.value()).orElseThrow().getVersion());
        account.credit(Amount.of(BigDecimal.valueOf(100), "XAF"));
        repository.save(account);
        jpaRepository.flush();
        versions.add(jpaRepository.findById(accountId.value()).orElseThrow().getVersion());
        account.credit(Amount.of(BigDecimal.valueOf(50), "XAF"));
        repository.save(account);
        jpaRepository.flush();
        versions.add(jpaRepository.findById(accountId.value()).orElseThrow().getVersion());

        // then
        assertThat(versions).containsExactly(0L, 1L, 2L);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void should_throw_an_optimistic_locking_failure_on_a_concurrent_update() {
        // given
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        Id accountId = Id.generate();
        Id customerId = Id.generate();
        tx.execute(status -> {
            Account account = Account.createCustomerAccount(accountId, customerId);
            repository.save(account);
            return null;
        });

        AccountEntity staleEntity = tx.execute(status -> {
            status.setRollbackOnly();
            return jpaRepository.findById(accountId.value()).orElseThrow();
        });

        tx.execute(status -> {
            AccountEntity fresh = jpaRepository.findById(accountId.value()).orElseThrow();
            fresh.setBalanceAmount(BigDecimal.valueOf(500));
            jpaRepository.saveAndFlush(fresh);
            return null;
        });

        // when
        Throwable thrown = catchThrowable(() -> tx.execute(status -> {
            staleEntity.setBalanceAmount(BigDecimal.valueOf(999));
            jpaRepository.saveAndFlush(staleEntity);
            return null;
        }));

        // then
        assertThat(staleEntity).isNotNull();
        assertThat(thrown)
                .describedAs("the stale copy still carries version 0 after another transaction committed version 1")
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);
    }
}