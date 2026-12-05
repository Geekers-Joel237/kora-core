package com.geekersjoel237.koracore.payment.integration.persistence;

import com.geekersjoel237.koracore.payment.adapters.out.persistence.JpaLedgerRepository;
import com.geekersjoel237.koracore.payment.domain.model.Ledger;
import com.geekersjoel237.koracore.payment.adapters.out.persistence.repository.SpringDataLedgerRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import com.geekersjoel237.koracore.shared.integration.persistence.AbstractRepositoryTest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class LedgerRepositoryTest extends AbstractRepositoryTest {

    @Autowired
    private JpaLedgerRepository repository;

    @Autowired
    private SpringDataLedgerRepository jpaRepository;

    @Test
    void should_return_the_bootstrapped_ledger_when_one_exists() {
        // given
        JpaLedgerRepository bootstrapped = repository;

        // when
        Ledger ledger = bootstrapped.findFirst();

        // then
        assertThat(ledger)
                .describedAs("the repository bootstraps one ledger before any test runs")
                .isNotNull();
        assertThat(ledger.snapshot().ledgerId()).isNotNull();
    }

    @Test
    void should_throw_illegal_state_when_no_ledger_exists() {
        // given
        jpaRepository.deleteAll();

        // when
        Throwable thrown = catchThrowable(() -> repository.findFirst());

        // then
        assertThat(thrown)
                .describedAs("Spring translates the IllegalStateException into InvalidDataAccessApiUsageException")
                .hasMessageContaining("No Ledger found");
    }
}