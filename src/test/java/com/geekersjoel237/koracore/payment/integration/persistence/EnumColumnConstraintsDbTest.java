package com.geekersjoel237.koracore.payment.integration.persistence;

import com.geekersjoel237.koracore.payment.domain.enums.HoldStatus;
import com.geekersjoel237.koracore.payment.domain.enums.LedgerEntryType;
import com.geekersjoel237.koracore.payment.domain.enums.PaymentMethod;
import com.geekersjoel237.koracore.payment.domain.enums.ResourceType;
import com.geekersjoel237.koracore.payment.domain.enums.TransactionType;
import com.geekersjoel237.koracore.payment.domain.enums.TriggerSource;
import com.geekersjoel237.koracore.payment.domain.model.AuthorizationRecord.AuthorizationStatus;
import com.geekersjoel237.koracore.payment.domain.model.state.TransactionState;
import com.geekersjoel237.koracore.shared.integration.persistence.AbstractRepositoryTest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.geekersjoel237.koracore.shared.integration.persistence.EnumColumnConstraint.allowedValues;
import static com.geekersjoel237.koracore.shared.integration.persistence.EnumColumnConstraint.namesOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class EnumColumnConstraintsDbTest extends AbstractRepositoryTest {

    @PersistenceContext
    private EntityManager em;

    @Test
    void should_accept_exactly_the_resource_types_in_accounts_resource_type() {
        // given
        var expected = namesOf(ResourceType.values());

        // when
        var allowed = allowedValues(em, "accounts", "ck_accounts_resource_type");

        // then
        assertThat(allowed).isEqualTo(expected);
    }

    @Test
    void should_accept_exactly_the_lifecycle_states_in_transactions_state() {
        // given
        var expected = lifecycleStates();

        // when
        var allowed = allowedValues(em, "transactions", "ck_transactions_state");

        // then
        assertThat(allowed).isEqualTo(expected);
    }

    @Test
    void should_accept_exactly_the_transaction_types_in_transactions_type() {
        // given
        var expected = namesOf(TransactionType.values());

        // when
        var allowed = allowedValues(em, "transactions", "ck_transactions_type");

        // then
        assertThat(allowed).isEqualTo(expected);
    }

    @Test
    void should_accept_exactly_the_payment_methods_in_transactions_payment_method() {
        // given
        var expected = namesOf(PaymentMethod.values());

        // when
        var allowed = allowedValues(em, "transactions", "ck_transactions_payment_method");

        // then
        assertThat(allowed)
                .describedAs("names, not the short provider codes the web layer answers")
                .isEqualTo(expected);
    }

    @Test
    void should_accept_exactly_debit_and_credit_in_ledger_entries_type() {
        // given
        var expected = namesOf(LedgerEntryType.values());

        // when
        var allowed = allowedValues(em, "ledger_entries", "ck_ledger_entries_type");

        // then
        assertThat(allowed).isEqualTo(expected);
    }

    @Test
    void should_accept_exactly_the_lifecycle_states_in_trx_state_historics_old_state() {
        // given
        var expected = lifecycleStates();

        // when
        var allowed = allowedValues(em, "trx_state_historics", "ck_trx_state_historics_old_state");

        // then
        assertThat(allowed).isEqualTo(expected);
    }

    @Test
    void should_accept_exactly_the_lifecycle_states_in_trx_state_historics_new_state() {
        // given
        var expected = lifecycleStates();

        // when
        var allowed = allowedValues(em, "trx_state_historics", "ck_trx_state_historics_new_state");

        // then
        assertThat(allowed).isEqualTo(expected);
    }

    @Test
    void should_accept_exactly_the_trigger_sources_in_trx_state_historics_triggered_by() {
        // given
        var expected = namesOf(TriggerSource.values());

        // when
        var allowed = allowedValues(em, "trx_state_historics", "ck_trx_state_historics_triggered_by");

        // then
        assertThat(allowed).isEqualTo(expected);
    }

    @Test
    void should_accept_exactly_the_authorization_statuses_in_authorization_records_status() {
        // given
        var expected = namesOf(AuthorizationStatus.values());

        // when
        var allowed = allowedValues(em, "authorization_records", "ck_authorization_records_status");

        // then
        assertThat(allowed).isEqualTo(expected);
    }

    @Test
    void should_accept_exactly_the_hold_statuses_in_funds_holds_status() {
        // given
        var expected = namesOf(HoldStatus.values());

        // when
        var allowed = allowedValues(em, "funds_holds", "ck_funds_holds_status");

        // then
        assertThat(allowed).isEqualTo(expected);
    }

    @Test
    void should_refuse_a_state_the_domain_does_not_define() {
        // given
        String value = "TELEPORTED";

        // when
        Throwable thrown = catchThrowable(() -> insertTransactionInState(value));

        // then
        assertThat(thrown)
                .hasStackTraceContaining("violates check constraint")
                .hasStackTraceContaining("ck_transactions_state");
    }

    @Test
    void should_refuse_an_unknown_old_state_even_though_the_column_is_nullable() {
        // given
        String value = "WOBBLY";

        // when
        Throwable thrown = catchThrowable(() -> insertHistoricWithOldState(value));

        // then
        assertThat(thrown)
                .hasStackTraceContaining("violates check constraint")
                .describedAs("a nullable enumerated column is still a closed set")
                .hasStackTraceContaining("ck_trx_state_historics_old_state");
    }

    /**
     * Native SQL on purpose: going through the repository would only prove that
     * Hibernate refuses to map an unknown value, which is the guarantee this ticket
     * exists because we could not rely on. The insert has to reach the database.
     */
    private void insertTransactionInState(String state) {
        String id = UUID.randomUUID().toString();
        em.createNativeQuery("""
                        INSERT INTO transactions
                            (id, transaction_number, from_account_id, to_account_id, state, type,
                             payment_method, amount, currency, occurred_at, created_at, updated_at)
                        VALUES
                            (:id, :id, 'account-from', 'account-to', :state, 'CASH_IN',
                             'ORANGE_MONEY', 1000.0000, 'XAF', now(), now(), now())
                        """)
                .setParameter("id", id)
                .setParameter("state", state)
                .executeUpdate();
    }

    private void insertHistoricWithOldState(String oldState) {
        String id = UUID.randomUUID().toString();
        em.createNativeQuery("""
                        INSERT INTO trx_state_historics
                            (id, transaction_id, old_state, new_state, occurred_at, created_at, updated_at)
                        VALUES
                            (:id, :id, :oldState, 'AUTHORIZED', now(), now(), now())
                        """)
                .setParameter("id", id)
                .setParameter("oldState", oldState)
                .executeUpdate();
    }

    private static Set<String> lifecycleStates() {
        return Arrays.stream(TransactionState.class.getDeclaredFields())
                .filter(field -> Modifier.isStatic(field.getModifiers()))
                .filter(field -> TransactionState.class.isAssignableFrom(field.getType()))
                .map(EnumColumnConstraintsDbTest::stateName)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static String stateName(Field field) {
        try {
            return ((TransactionState) field.get(null)).name();
        } catch (IllegalAccessException e) {
            throw new AssertionError("cannot read " + field.getName() + " on TransactionState", e);
        }
    }
}
