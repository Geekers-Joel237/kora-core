package com.geekersjoel237.koracore.payment.contract;

import com.geekersjoel237.koracore.payment.adapters.in.rest.api.history.HistoryAction;
import com.geekersjoel237.koracore.payment.application.query.history.HistoryCursor;
import com.geekersjoel237.koracore.payment.application.query.history.TransactionHistoryQuery;
import com.geekersjoel237.koracore.payment.application.query.history.TransactionKind;
import com.geekersjoel237.koracore.payment.application.query.history.TransactionSummary;
import com.geekersjoel237.koracore.payment.domain.enums.CustomerStatus;
import com.geekersjoel237.koracore.payment.domain.enums.PaymentMethod;
import com.geekersjoel237.koracore.payment.domain.exception.AccountNotFoundException;
import com.geekersjoel237.koracore.shared.application.cqrs.paging.PageResult;
import com.geekersjoel237.koracore.shared.contract.ContractTest;
import com.geekersjoel237.koracore.shared.contract.ContractTokens;
import com.geekersjoel237.koracore.shared.domain.vo.Amount;
import com.geekersjoel237.koracore.shared.domain.vo.Id;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static com.geekersjoel237.koracore.shared.contract.ContractRequests.get;
import static com.geekersjoel237.koracore.shared.contract.ContractSnapshot.assertMatches;
import static org.assertj.core.api.Assertions.assertThat;

@ContractTest(HistoryAction.class)
@Import(PaymentQueryDoubles.class)
class HistoryContractTest {

    private static final TransactionSummary DEPOSIT = new TransactionSummary(
            new Id("88888888-8888-8888-8888-888888888881"), "TRX-20261118-E7B35A6B",
            TransactionKind.DEPOSIT, CustomerStatus.COMPLETED,
            new Amount(new BigDecimal("20000"), "XAF"), PaymentMethod.MOBILE_MONEY, null,
            Instant.parse("2026-11-18T09:15:00Z"));
    private static final TransactionSummary TRANSFER_SENT = new TransactionSummary(
            new Id("88888888-8888-8888-8888-888888888882"), "TRX-20261119-F8C46B7C",
            TransactionKind.TRANSFER_SENT, CustomerStatus.PENDING,
            new Amount(new BigDecimal("5000"), "XAF"), null, "+237690000001",
            Instant.parse("2026-11-19T14:30:00Z"));

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private PaymentQueryDoubles.ProgrammableHistory history;

    @Autowired
    private ContractTokens tokens;

    @BeforeEach
    void reset() {
        history.reset();
    }

    @Test
    void should_carry_a_next_cursor_on_a_page_with_more_to_come() {
        // given
        history.answer(query -> new PageResult<>(List.of(TRANSFER_SENT, DEPOSIT), true));

        // when
        MvcTestResult response = history("/payments/history?limit=2");

        // then
        assertMatches("payment/history/200-page-with-next", response);
    }

    @Test
    void should_carry_no_cursor_on_the_last_page() {
        // given
        history.answer(query -> new PageResult<>(List.of(DEPOSIT), false));

        // when
        MvcTestResult response = history("/payments/history");

        // then
        assertMatches("payment/history/200-last-page", response);
    }

    @Test
    void should_answer_an_empty_page_for_an_empty_history() {
        // given
        history.answer(query -> new PageResult<>(List.of(), false));

        // when
        MvcTestResult response = history("/payments/history");

        // then
        assertMatches("payment/history/200-empty", response);
    }

    @Test
    void should_hand_the_filters_cursor_and_limit_to_the_query_as_typed_values() {
        // given
        history.answer(query -> new PageResult<>(List.of(DEPOSIT), true));
        String cursor = new String(history("/payments/history").getResponse().getContentAsByteArray(), StandardCharsets.UTF_8)
                .replaceAll("(?s).*\"nextCursor\":\"([^\"]+)\".*", "$1");

        // when
        history("/payments/history?status=COMPLETED&kind=DEPOSIT&from=2026-11-01&to=2026-11-19&limit=5&cursor=" + cursor);

        // then
        TransactionHistoryQuery query = history.lastQuery();
        assertThat(query.customerId()).isEqualTo(new Id(ContractTokens.CUSTOMER_ID));
        assertThat(query.filter().status()).isEqualTo(CustomerStatus.COMPLETED);
        assertThat(query.filter().kind()).isEqualTo(TransactionKind.DEPOSIT);
        assertThat(query.filter().from()).isEqualTo(LocalDate.parse("2026-11-01"));
        assertThat(query.filter().to()).isEqualTo(LocalDate.parse("2026-11-19"));
        assertThat(query.pagination().limit()).isEqualTo(5);
        assertThat(query.after()).isEqualTo(new HistoryCursor(DEPOSIT.date(), DEPOSIT.transactionId()));
    }

    @Test
    void should_answer_400_listing_the_accepted_values_for_an_unknown_status() {
        // given
        String contract = "payment/history/400-unknown-status";

        // when
        MvcTestResult response = history("/payments/history?status=PAID");

        // then
        assertMatches(contract, response);
    }

    @Test
    void should_answer_400_for_a_date_that_is_not_iso() {
        // given
        String contract = "payment/history/400-date-not-iso";

        // when
        MvcTestResult response = history("/payments/history?from=19-11-2026");

        // then
        assertMatches(contract, response);
    }

    @Test
    void should_answer_400_for_a_from_after_to() {
        // given
        String contract = "payment/history/400-from-after-to";

        // when
        MvcTestResult response = history("/payments/history?from=2026-11-19&to=2026-11-01");

        // then
        assertMatches(contract, response);
    }

    @Test
    void should_answer_400_for_a_limit_above_the_maximum() {
        // given
        String contract = "payment/history/400-limit-above-maximum";

        // when
        MvcTestResult response = history("/payments/history?limit=101");

        // then
        assertMatches(contract, response);
    }

    @Test
    void should_answer_400_for_an_unreadable_cursor() {
        // given
        String contract = "payment/history/400-cursor-invalid";

        // when
        MvcTestResult response = history("/payments/history?cursor=not-a-cursor");

        // then
        assertMatches(contract, response);
    }

    @Test
    void should_answer_404_when_the_wallet_does_not_exist() {
        // given
        history.fail(new AccountNotFoundException("Account not found for customer"));

        // when
        MvcTestResult response = history("/payments/history");

        // then
        assertMatches("payment/history/404-account-not-found", response);
    }

    @Test
    void should_answer_401_unauthenticated_without_a_token() {
        // given
        String contract = "payment/history/401-no-token";

        // when
        MvcTestResult response = get(mvc, "/payments/history", null);

        // then
        assertMatches(contract, response);
    }

    @Test
    void should_answer_403_to_an_operator_reading_a_customer_history() {
        // given
        String contract = "payment/history/403-admin-token";

        // when
        MvcTestResult response = get(mvc, "/payments/history", tokens.admin());

        // then
        assertMatches(contract, response);
    }

    private MvcTestResult history(String pathAndQuery) {
        return get(mvc, pathAndQuery, tokens.customer());
    }
}
