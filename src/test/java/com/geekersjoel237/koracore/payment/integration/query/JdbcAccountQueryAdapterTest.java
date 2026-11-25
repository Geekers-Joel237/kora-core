package com.geekersjoel237.koracore.payment.integration.query;

import com.geekersjoel237.koracore.payment.adapters.out.query.JdbcReadAccountQueryAdapter;
import com.geekersjoel237.koracore.payment.application.query.balance.BalanceResult;
import com.geekersjoel237.koracore.shared.integration.persistence.AbstractRepositoryTest;
import com.geekersjoel237.koracore.shared.domain.vo.Amount;
import com.geekersjoel237.koracore.shared.domain.vo.Id;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class JdbcAccountQueryAdapterTest extends AbstractRepositoryTest {

    @Autowired
    private JdbcReadAccountQueryAdapter adapter;
    @Autowired
    private NamedParameterJdbcTemplate jdbc;

    private QueryFixtures given;
    private final Id customer = Id.generate();
    private final Id walletId = Id.generate();

    @BeforeEach
    void setUp() {
        given = new QueryFixtures(jdbc);
    }

    @Test
    void should_read_the_balance_of_a_customer_wallet() {
        // given
        given.wallet(walletId.value(), customer.value(), "12500.0000");

        // when
        BalanceResult balance = adapter.findBalance(customer).orElseThrow();

        // then
        assertThat(balance.accountId()).isEqualTo(walletId.value());
        assertThat(balance.accountNumber()).isEqualTo("ACC-" + walletId.value());
        assertThat(balance.balance()).isEqualTo(new Amount(new BigDecimal("12500.0000"), "XAF"));
    }

    @Test
    void should_report_the_ledger_balance_minus_active_holds_as_available() {
        // given
        given.wallet(walletId.value(), customer.value(), "12500.0000");
        given.transaction("tx-held", walletId.value(), walletId.value(), "CASH_OUT", "INITIALIZED",
                "5000", Instant.now());
        given.transaction("tx-done", walletId.value(), walletId.value(), "CASH_OUT", "COMPLETED",
                "2000", Instant.now());
        given.hold(walletId.value(), "tx-held", "5000", "ACTIVE");
        given.hold(walletId.value(), "tx-done", "2000", "CONSUMED");

        // when
        BalanceResult balance = adapter.findBalance(customer).orElseThrow();

        // then
        assertThat(balance.balance()).isEqualTo(new Amount(new BigDecimal("12500.0000"), "XAF"));
        assertThat(balance.available()).isEqualTo(new Amount(new BigDecimal("7500.0000"), "XAF"));
    }

    @Test
    void should_find_the_wallet_id_of_a_customer() {
        // given
        given.wallet(walletId.value(), customer.value(), "0.0000");

        // when
        var found = adapter.findWalletId(customer);

        // then
        assertThat(found).contains(walletId);
    }

    @Test
    void should_find_nothing_for_an_unknown_customer() {
        // given
        Id unknown = Id.generate();

        // when
        var balance = adapter.findBalance(unknown);
        var walletOfUnknown = adapter.findWalletId(unknown);

        // then
        assertThat(balance).isEmpty();
        assertThat(walletOfUnknown).isEmpty();
    }

    @Test
    void should_not_hand_back_a_float_account_that_shares_the_resource_id() {
        // given
        given.account(Id.generate().value(), customer.value(), "FLOAT_ACCOUNT", "999999.0000");

        // when
        var found = adapter.findWalletId(customer);
        var balance = adapter.findBalance(customer);

        // then
        assertThat(found).isEmpty();
        assertThat(balance).isEmpty();
    }

    @Test
    void should_ignore_a_soft_deleted_wallet() {
        // given
        given.wallet(walletId.value(), customer.value(), "5000.0000");
        jdbc.update("UPDATE accounts SET deleted_at = now() WHERE id = :id",
                Map.of("id", walletId.value()));

        // when
        var balance = adapter.findBalance(customer);

        // then
        assertThat(balance).isEmpty();
    }
}
