package com.geekersjoel237.koracore.payment.e2e;

import com.geekersjoel237.koracore.payment.adapters.in.rest.api.cashIn.CashInRequest;
import com.geekersjoel237.koracore.payment.adapters.in.rest.api.cashOut.CashOutRequest;
import com.geekersjoel237.koracore.payment.adapters.in.rest.api.history.TransactionHistoryResponse;
import com.geekersjoel237.koracore.payment.adapters.in.rest.api.history.TransactionHistoryResponse.Item;
import com.geekersjoel237.koracore.payment.adapters.in.rest.api.transfer.TransferRequest;
import com.geekersjoel237.koracore.shared.e2e.AbstractE2ETest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

class TransactionHistoryE2ETest extends AbstractE2ETest {

    private static final String PREFIX = "+237";
    private static final String PHONE_A = "700000001";
    private static final String PHONE_B = "700000002";
    private static final String PIN = "123456";
    private static final String PM = "ORANGE_MONEY";

    private SetupData alice;
    private SetupData bob;

    @BeforeEach
    void setupUsers() {
        alice = setupCustomerWithAccount("alice@history.test", "Alice", PREFIX, PHONE_A, PIN);
        bob = setupCustomerWithAccount("bob@history.test", "Bob", PREFIX, PHONE_B, PIN);
    }

    private void cashIn(SetupData user, int amount) {
        postWithToken("/payments/cash-in", new CashInRequest(PIN, BigDecimal.valueOf(amount), "XAF", PM),
                user.tokens().accessToken(), Object.class);
    }

    private void cashOut(SetupData user, int amount) {
        postWithToken("/payments/cash-out", new CashOutRequest(PIN, BigDecimal.valueOf(amount), "XAF", PM),
                user.tokens().accessToken(), Object.class);
    }

    private void transferToBob(int amount) {
        postWithToken("/payments/transfer",
                new TransferRequest(PIN, BigDecimal.valueOf(amount), "XAF", PREFIX, PHONE_B),
                alice.tokens().accessToken(), Object.class);
    }

    private void aliceDepositsWithdrawsAndSends() {
        cashIn(alice, 10_000);
        cashOut(alice, 2_000);
        transferToBob(5_000);
    }

    private ResponseEntity<TransactionHistoryResponse> history(SetupData user, String query) {
        return getWithToken("/payments/history" + (query == null ? "" : "?" + query),
                user.tokens().accessToken(), TransactionHistoryResponse.class);
    }

    private ResponseEntity<String> rawHistory(String query) {
        return getWithToken("/payments/history?" + query, alice.tokens().accessToken(), String.class);
    }

    @Test
    void should_return_an_empty_history_for_a_new_account() {
        // given
        String noFilter = null;

        // when
        ResponseEntity<TransactionHistoryResponse> response = history(alice, noFilter);

        // then
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().items()).isEmpty();
        assertThat(response.getBody().nextCursor()).isNull();
    }

    @Test
    void should_return_401_without_token() {
        // given
        String history = url("/payments/history");

        // when
        ResponseEntity<String> response = http.getForEntity(history, String.class);

        // then
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void should_list_what_the_customer_did_most_recent_first() {
        // given
        aliceDepositsWithdrawsAndSends();

        // when
        TransactionHistoryResponse body = history(alice, null).getBody();

        // then
        assertThat(body.items()).extracting(Item::kind)
                .containsExactly("TRANSFER_SENT", "WITHDRAWAL", "DEPOSIT");
        assertThat(body.items()).extracting(Item::status).containsOnly("COMPLETED");
        assertThat(body.items()).extracting(Item::amount)
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("-5000"), new BigDecimal("-2000"), new BigDecimal("10000"));
        assertThat(body.items()).extracting(Item::currency).containsOnly("XAF");
        assertThat(body.items()).allSatisfy(item -> {
            assertThat(item.reference()).isNotBlank();
            assertThat(item.date()).isNotNull();
        });
    }

    @Test
    void should_name_the_channel_of_a_deposit_and_the_masked_counterpart_of_a_transfer() {
        // given
        aliceDepositsWithdrawsAndSends();

        // when
        TransactionHistoryResponse body = history(alice, null).getBody();
        Item sent = body.items().getFirst();
        Item deposit = body.items().getLast();

        // then
        assertThat(sent.counterpart()).isEqualTo("+237700***002");
        assertThat(sent.channel()).isNull();
        assertThat(deposit.channel()).isEqualTo("ORANGE_MONEY");
        assertThat(deposit.counterpart()).isNull();
    }

    @Test
    void should_show_the_receiver_a_received_transfer_from_the_masked_sender() {
        // given
        aliceDepositsWithdrawsAndSends();

        // when
        Item received = history(bob, null).getBody().items().getFirst();

        // then
        assertThat(received.kind()).isEqualTo("TRANSFER_RECEIVED");
        assertThat(received.amount()).isEqualByComparingTo("5000");
        assertThat(received.counterpart()).isEqualTo("+237700***001");
    }

    @Test
    void should_expose_no_lifecycle_detail() {
        // given
        aliceDepositsWithdrawsAndSends();

        // when
        String body = rawHistory("limit=20").getBody();

        // then
        assertThat(body).doesNotContain("stateHistory", "\"state\"", "transactionId", "SETTLED", "CAPTURED");
    }

    @Test
    void should_filter_by_kind() {
        // given
        aliceDepositsWithdrawsAndSends();

        // when
        var deposits = history(alice, "kind=DEPOSIT").getBody().items();

        // then
        assertThat(deposits)
                .extracting(Item::kind).containsExactly("DEPOSIT");
    }

    @Test
    void should_filter_by_customer_status() {
        // given
        aliceDepositsWithdrawsAndSends();

        // when
        var completed = history(alice, "status=COMPLETED").getBody().items();
        var failed = history(alice, "status=FAILED").getBody().items();

        // then
        assertThat(completed).hasSize(3);
        assertThat(failed).isEmpty();
    }

    @Test
    void should_filter_by_calendar_days() {
        // given
        aliceDepositsWithdrawsAndSends();
        LocalDate today = LocalDate.now(ZoneId.of("Africa/Douala"));

        // when
        var ofToday = history(alice, "from=" + today + "&to=" + today).getBody().items();
        var ofLongAgo = history(alice, "from=2000-01-01&to=2000-01-31").getBody().items();

        // then
        assertThat(ofToday).hasSize(3);
        assertThat(ofLongAgo).isEmpty();
    }

    @Test
    void should_page_through_the_history_with_the_cursor() {
        // given
        aliceDepositsWithdrawsAndSends();

        // when
        TransactionHistoryResponse first = history(alice, "limit=2").getBody();
        TransactionHistoryResponse second = history(alice, "limit=2&cursor=" + first.nextCursor()).getBody();

        // then
        assertThat(first.items()).extracting(Item::kind).containsExactly("TRANSFER_SENT", "WITHDRAWAL");
        assertThat(first.nextCursor()).isNotBlank();
        assertThat(second.items()).extracting(Item::kind).containsExactly("DEPOSIT");
        assertThat(second.nextCursor()).isNull();
    }

    @Test
    void should_reject_an_unknown_status() {
        // given
        String query = "status=SETTLED";

        // when
        var response = rawHistory(query);

        // then
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void should_reject_an_unknown_kind() {
        // given
        String query = "kind=CASH_IN";

        // when
        var response = rawHistory(query);

        // then
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void should_reject_a_malformed_date() {
        // given
        String query = "from=2026-13-01";

        // when
        var response = rawHistory(query);

        // then
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void should_reject_a_window_ending_before_it_starts() {
        // given
        String query = "from=2026-10-02&to=2026-10-01";

        // when
        var response = rawHistory(query);

        // then
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void should_reject_a_forged_cursor() {
        // given
        String query = "cursor=not-a-cursor";

        // when
        var response = rawHistory(query);

        // then
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void should_reject_a_limit_outside_its_bounds() {
        // given
        String belowTheMinimum = "limit=0";
        String aboveTheMaximum = "limit=101";

        // when
        var below = rawHistory(belowTheMinimum);
        var above = rawHistory(aboveTheMaximum);

        // then
        assertThat(below.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(above.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }
}
