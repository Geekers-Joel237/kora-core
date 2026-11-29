package com.geekersjoel237.koracore.payment.e2e;

import com.geekersjoel237.koracore.shared.e2e.AbstractE2ETest;
import com.geekersjoel237.koracore.payment.adapters.in.rest.api.cashIn.CashInRequest;
import com.geekersjoel237.koracore.payment.adapters.in.rest.api.cashOut.CashOutRequest;
import com.geekersjoel237.koracore.payment.adapters.in.rest.api.shared.TransactionResponse;
import com.geekersjoel237.koracore.payment.adapters.in.rest.api.transfer.TransferRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

class MoneyIntegrityE2ETest extends AbstractE2ETest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void should_leave_a_zero_balance_after_a_cash_in_and_an_equal_cash_out() {
        // given
        BigDecimal amount = new BigDecimal("5000");
        SetupData ctx = setupCustomerWithAccount("mi1@example.com", "MI1", "+225", "07000004001", "1234");

        // when
        postWithToken("/payments/cash-in",
                new CashInRequest("1234", amount, "XAF", "ORANGE_MONEY"),
                ctx.tokens().accessToken(), TransactionResponse.class);
        postWithToken("/payments/cash-out",
                new CashOutRequest("1234", amount, "XAF", "ORANGE_MONEY"),
                ctx.tokens().accessToken(), TransactionResponse.class);

        // then
        var account = accountRepository.findByCustomerId(ctx.customerId()).orElseThrow();
        assertThat(account.snapshot().balance().solde().value())
                .isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void should_sum_all_credits_minus_debits_to_zero() {
        // given
        BigDecimal amount = new BigDecimal("2000");
        SetupData ctx = setupCustomerWithAccount("mi2@example.com", "MI2", "+225", "07000004002", "1234");
        postWithToken("/payments/cash-in",
                new CashInRequest("1234", amount, "XAF", "ORANGE_MONEY"),
                ctx.tokens().accessToken(), TransactionResponse.class);

        // when
        BigDecimal imbalance = new BigDecimal(Objects.requireNonNull(jdbcTemplate.queryForObject("""
                SELECT SUM(CASE WHEN type = 'CREDIT' THEN amount ELSE 0 END)
                     - SUM(CASE WHEN type = 'DEBIT'  THEN amount ELSE 0 END)
                FROM ledger_entries WHERE deleted_at IS NULL
                """, Object.class)).toString());

        // then
        assertThat(imbalance).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void should_keep_the_total_balance_constant_through_a_transfer() {
        // given
        BigDecimal cashIn   = new BigDecimal("10000");
        BigDecimal transfer = new BigDecimal("4000");
        SetupData sender   = setupCustomerWithAccount("mi3s@example.com", "MI3S", "+225", "07000004003", "1234");
        SetupData receiver = setupCustomerWithAccount("mi3r@example.com", "MI3R", "+225", "07000004004", "5678");
        postWithToken("/payments/cash-in",
                new CashInRequest("1234", cashIn, "XAF", "ORANGE_MONEY"),
                sender.tokens().accessToken(), TransactionResponse.class);

        // when
        postWithToken("/payments/transfer",
                new TransferRequest("1234", transfer, "XAF", "+225", "07000004004"),
                sender.tokens().accessToken(), TransactionResponse.class);

        // then
        var senderBalance   = accountRepository.findByCustomerId(sender.customerId()).orElseThrow()
                .snapshot().balance().solde().value();
        var receiverBalance = accountRepository.findByCustomerId(receiver.customerId()).orElseThrow()
                .snapshot().balance().solde().value();
        assertThat(senderBalance.add(receiverBalance)).isEqualByComparingTo(cashIn);
    }

    @Test
    void should_answer_200_to_every_concurrent_cash_in() throws Exception {
        // given
        int threadCount = 5;
        BigDecimal perCashIn = new BigDecimal("1000");
        SetupData ctx = setupCustomerWithAccount("mi4@example.com", "MI4", "+225", "07000004005", "1234");
        String token = ctx.tokens().accessToken();
        ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        List<Future<Integer>> futures = new ArrayList<>();

        // when
        for (int i = 0; i < threadCount; i++) {
            futures.add(pool.submit(() -> postWithToken("/payments/cash-in",
                    new CashInRequest("1234", perCashIn, "XAF", "ORANGE_MONEY"),
                    token, TransactionResponse.class).getStatusCode().value()));
        }
        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> f : futures) statuses.add(f.get());
        pool.shutdown();

        // then
        assertThat(statuses).allMatch(s -> s == 200);
    }

    @Test
    void should_hold_the_double_entry_invariant_after_multiple_operations() {
        // given
        BigDecimal cashIn   = new BigDecimal("8000");
        BigDecimal cashOut  = new BigDecimal("3000");
        BigDecimal transfer = new BigDecimal("2000");
        SetupData sender   = setupCustomerWithAccount("mi5s@example.com", "MI5S", "+225", "07000004006", "1234");
        setupCustomerWithAccount("mi5r@example.com", "MI5R", "+225", "07000004007", "5678");
        postWithToken("/payments/cash-in",
                new CashInRequest("1234", cashIn, "XAF", "ORANGE_MONEY"),
                sender.tokens().accessToken(), TransactionResponse.class);
        postWithToken("/payments/cash-out",
                new CashOutRequest("1234", cashOut, "XAF", "ORANGE_MONEY"),
                sender.tokens().accessToken(), TransactionResponse.class);
        postWithToken("/payments/transfer",
                new TransferRequest("1234", transfer, "XAF", "+225", "07000004007"),
                sender.tokens().accessToken(), TransactionResponse.class);

        // when
        Long violations = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM (
                    SELECT transaction_id
                    FROM ledger_entries WHERE deleted_at IS NULL
                    GROUP BY transaction_id
                    HAVING SUM(CASE WHEN type = 'CREDIT' THEN amount ELSE 0 END)
                        != SUM(CASE WHEN type = 'DEBIT'  THEN amount ELSE 0 END)
                ) v
                """, Long.class);

        // then
        assertThat(violations).isZero();
    }
}