package com.geekersjoel237.koracore.payment.unit.application;

import com.geekersjoel237.koracore.payment.application.query.history.HistoryCriteria;
import com.geekersjoel237.koracore.payment.application.query.history.HistoryCursor;
import com.geekersjoel237.koracore.payment.application.query.history.HistoryFilter;
import com.geekersjoel237.koracore.payment.application.query.history.TransactionHistoryQuery;
import com.geekersjoel237.koracore.payment.application.query.history.TransactionKind;
import com.geekersjoel237.koracore.payment.application.query.history.TransactionRow;
import com.geekersjoel237.koracore.payment.application.query.history.TransactionSummary;
import com.geekersjoel237.koracore.payment.application.query.history.TransactionHistoryService;
import com.geekersjoel237.koracore.payment.domain.enums.CustomerStatus;
import com.geekersjoel237.koracore.payment.domain.enums.PaymentMethod;
import com.geekersjoel237.koracore.payment.domain.enums.TransactionType;
import com.geekersjoel237.koracore.payment.domain.exception.AccountNotFoundException;
import com.geekersjoel237.koracore.payment.domain.model.Account;
import com.geekersjoel237.koracore.payment.ports.in.TransactionHistoryQueryHandler;
import com.geekersjoel237.koracore.payment.unit.doubles.InMemoryAccountRepository;
import com.geekersjoel237.koracore.payment.unit.doubles.InMemoryReadAccountRepository;
import com.geekersjoel237.koracore.payment.unit.doubles.InMemoryReadTransactionRepository;
import com.geekersjoel237.koracore.shared.application.cqrs.paging.PageResult;
import com.geekersjoel237.koracore.shared.application.cqrs.paging.Pagination;
import com.geekersjoel237.koracore.shared.domain.vo.Amount;
import com.geekersjoel237.koracore.shared.domain.vo.Id;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import static com.geekersjoel237.koracore.payment.domain.model.state.TransactionState.AUTHORIZATION_FAILED;
import static com.geekersjoel237.koracore.payment.domain.model.state.TransactionState.CAPTURE_FAILED;
import static com.geekersjoel237.koracore.payment.domain.model.state.TransactionState.FAILED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.tuple;

class TransactionHistoryServiceTest {

    private static final ZoneId DOUALA = ZoneId.of("Africa/Douala");
    private static final Id CUSTOMER = new Id("cust-001");
    private static final Id WALLET = new Id("account-00000001");
    private static final Id OTHER_WALLET = new Id("account-00000002");
    private static final Id FLOAT = new Id("account-float");
    private static final Amount AMOUNT_10K = Amount.of(BigDecimal.valueOf(10_000), "XAF");
    private static final Instant NOW = Instant.parse("2026-10-13T10:00:00Z");

    private InMemoryReadTransactionRepository transactions;
    private TransactionHistoryQueryHandler history;

    @BeforeEach
    void setUp() {
        transactions = new InMemoryReadTransactionRepository();
        history = historyOf(WALLET, transactions);
    }

    private static TransactionHistoryQueryHandler historyOf(Id wallet, InMemoryReadTransactionRepository rows) {
        InMemoryAccountRepository accounts = new InMemoryAccountRepository();
        accounts.save(Account.createCustomerAccount(wallet, CUSTOMER));
        return new TransactionHistoryService(new InMemoryReadAccountRepository(accounts), rows, DOUALA);
    }

    private PageResult<TransactionSummary> read(HistoryFilter filter) {
        return history.execute(new TransactionHistoryQuery(CUSTOMER, filter, null, Pagination.firstPage()));
    }

    private TransactionSummary readOnly() {
        return read(HistoryFilter.empty()).content().getFirst();
    }

    private static TransactionRow row(TransactionType type, Id from, Id to, String state, PaymentMethod method,
                                      String counterpartPrefix, String counterpartNumber) {
        return new TransactionRow("trx-1", "TRX-1", type, state, AMOUNT_10K, method,
                from.value(), to.value(), counterpartPrefix, counterpartNumber, NOW);
    }

    private static TransactionRow deposit(String state) {
        return row(TransactionType.CASH_IN, FLOAT, WALLET, state, PaymentMethod.ORANGE_MONEY, null, null);
    }

    private static TransactionRow withdrawal() {
        return row(TransactionType.CASH_OUT, WALLET, FLOAT, "COMPLETED", PaymentMethod.MOBILE_MONEY, null, null);
    }

    private static TransactionRow transferToOther() {
        return row(TransactionType.P2P_TRANSFER, WALLET, OTHER_WALLET, "COMPLETED", PaymentMethod.WALLET,
                "+237", "699887766");
    }

    @Test
    void should_ask_the_query_port_for_the_wallet_of_the_customer() {
        // given
        HistoryFilter nothing = HistoryFilter.empty();

        // when
        read(nothing);

        // then
        assertThat(transactions.lastWalletId()).isEqualTo(WALLET);
    }

    @Test
    void should_throw_when_the_customer_has_no_account() {
        // given
        var query = new TransactionHistoryQuery(new Id("ghost"), HistoryFilter.empty(), null, Pagination.firstPage());

        // when
        Throwable thrown = catchThrowable(() -> history.execute(query));

        // then
        assertThat(thrown)
                .isInstanceOf(AccountNotFoundException.class)
                .hasMessageContaining("ghost");
    }

    @Test
    void should_read_a_cash_in_as_a_deposit() {
        // given
        transactions.give(deposit("COMPLETED"));

        // when
        TransactionSummary summary = readOnly();

        // then
        assertThat(summary.kind()).isEqualTo(TransactionKind.DEPOSIT);
    }

    @Test
    void should_read_a_cash_out_as_a_withdrawal() {
        // given
        transactions.give(withdrawal());

        // when
        TransactionSummary summary = readOnly();

        // then
        assertThat(summary.kind()).isEqualTo(TransactionKind.WITHDRAWAL);
    }

    @Test
    void should_read_one_transfer_as_sent_by_the_sender_and_received_by_the_receiver() {
        // given
        transactions.give(transferToOther());
        InMemoryReadTransactionRepository receiverRows = new InMemoryReadTransactionRepository();
        receiverRows.give(transferToOther());

        // when
        TransactionSummary asSender = readOnly();
        TransactionSummary asReceiver = historyOf(OTHER_WALLET, receiverRows)
                .execute(new TransactionHistoryQuery(CUSTOMER, HistoryFilter.empty(), null, Pagination.firstPage()))
                .content().getFirst();

        // then
        assertThat(asSender.kind()).isEqualTo(TransactionKind.TRANSFER_SENT);
        assertThat(asReceiver.kind()).isEqualTo(TransactionKind.TRANSFER_RECEIVED);
    }

    @Test
    void should_show_the_customer_status_instead_of_the_lifecycle_state() {
        // given
        transactions.give(deposit("SETTLEMENT_PENDING"));

        // when
        TransactionSummary summary = readOnly();

        // then
        assertThat(summary.status()).isEqualTo(CustomerStatus.COMPLETED);
    }

    @Test
    void should_sign_the_amount_negative_when_money_leaves_the_wallet() {
        // given
        transactions.give(withdrawal());

        // when
        TransactionSummary summary = readOnly();

        // then
        assertThat(summary.signedAmount()).isEqualByComparingTo("-10000");
    }

    @Test
    void should_sign_the_amount_positive_when_money_arrives_in_the_wallet() {
        // given
        transactions.give(deposit("COMPLETED"));

        // when
        TransactionSummary summary = readOnly();

        // then
        assertThat(summary.signedAmount()).isEqualByComparingTo("10000");
    }

    @Test
    void should_name_the_channel_of_a_deposit() {
        // given
        transactions.give(deposit("COMPLETED"));

        // when
        TransactionSummary summary = readOnly();

        // then
        assertThat(summary.channel()).isEqualTo(PaymentMethod.ORANGE_MONEY);
    }

    @Test
    void should_name_no_channel_for_a_transfer() {
        // given
        transactions.give(transferToOther());

        // when
        TransactionSummary summary = readOnly();

        // then
        assertThat(summary.channel()).isNull();
    }

    @Test
    void should_mask_the_counterpart_of_a_transfer() {
        // given
        transactions.give(transferToOther());

        // when
        TransactionSummary summary = readOnly();

        // then
        assertThat(summary.counterpart()).isEqualTo("+237699***766");
    }

    @Test
    void should_name_no_counterpart_for_a_deposit() {
        // given
        transactions.give(deposit("COMPLETED"));

        // when
        TransactionSummary summary = readOnly();

        // then
        assertThat(summary.counterpart()).isNull();
    }

    @Test
    void should_survive_a_transfer_whose_counterpart_could_not_be_joined() {
        // given
        transactions.give(row(TransactionType.P2P_TRANSFER, WALLET, OTHER_WALLET, "COMPLETED",
                PaymentMethod.WALLET, null, null));

        // when
        TransactionSummary summary = readOnly();

        // then
        assertThat(summary.counterpart())
                .describedAs("the counterparty account may since have been deleted: the join returns nulls")
                .isNull();
    }

    @Test
    void should_carry_the_reference_the_amount_and_the_date() {
        // given
        transactions.give(deposit("COMPLETED"));

        // when
        TransactionSummary summary = readOnly();

        // then
        assertThat(summary.reference()).isEqualTo("TRX-1");
        assertThat(summary.amount()).isEqualTo(AMOUNT_10K);
        assertThat(summary.date()).isEqualTo(NOW);
    }

    @Test
    void should_point_the_cursor_at_the_item_itself() {
        // given
        transactions.give(deposit("COMPLETED"));

        // when
        TransactionSummary summary = readOnly();

        // then
        assertThat(summary.cursor()).isEqualTo(new HistoryCursor(NOW, new Id("trx-1")));
    }

    @Test
    void should_ask_for_everything_when_nothing_is_filtered() {
        // given
        HistoryFilter nothing = HistoryFilter.empty();

        // when
        read(nothing);

        // then
        HistoryCriteria criteria = transactions.lastCriteria();
        assertThat(criteria.states()).isEmpty();
        assertThat(criteria.kind()).isNull();
        assertThat(criteria.from()).isNull();
        assertThat(criteria.until()).isNull();
        assertThat(criteria.after()).isNull();
    }

    @Test
    void should_translate_a_status_into_the_states_behind_it() {
        // given
        HistoryFilter failed = new HistoryFilter(CustomerStatus.FAILED, null, null, null);

        // when
        read(failed);

        // then
        assertThat(transactions.lastCriteria().states())
                .containsExactlyInAnyOrder(FAILED, AUTHORIZATION_FAILED, CAPTURE_FAILED);
    }

    @Test
    void should_pass_the_kind_through() {
        // given
        HistoryFilter received = new HistoryFilter(null, TransactionKind.TRANSFER_RECEIVED, null, null);

        // when
        read(received);

        // then
        assertThat(transactions.lastCriteria().kind()).isEqualTo(TransactionKind.TRANSFER_RECEIVED);
    }

    @Test
    void should_turn_calendar_days_into_a_half_open_window_in_the_local_zone() {
        // given
        HistoryFilter october = new HistoryFilter(null, null, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31));

        // when
        read(october);

        // then
        assertThat(transactions.lastCriteria().from())
                .describedAs("Douala is UTC+1")
                .isEqualTo(Instant.parse("2026-09-30T23:00:00Z"));
        assertThat(transactions.lastCriteria().until())
                .describedAs("the last day counts up to its own midnight")
                .isEqualTo(Instant.parse("2026-10-31T23:00:00Z"));
    }

    @Test
    void should_refuse_a_window_that_ends_before_it_starts() {
        // given
        LocalDate start = LocalDate.of(2026, 10, 2);
        LocalDate end = LocalDate.of(2026, 10, 1);

        // when
        Throwable thrown = catchThrowable(() -> new HistoryFilter(null, null, start, end));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_forward_the_cursor_and_the_limit() {
        // given
        HistoryCursor after = new HistoryCursor(NOW, new Id("trx-9"));
        Pagination limit = Pagination.of(5);

        // when
        history.execute(new TransactionHistoryQuery(CUSTOMER, HistoryFilter.empty(), after, limit));

        // then
        assertThat(transactions.lastCriteria().after()).isEqualTo(after);
        assertThat(transactions.lastPagination()).isEqualTo(limit);
    }

    @Test
    void should_keep_the_next_page_flag_of_the_query() {
        // given
        transactions.give(deposit("COMPLETED"), deposit("COMPLETED"));

        // when
        PageResult<TransactionSummary> page = history.execute(
                new TransactionHistoryQuery(CUSTOMER, HistoryFilter.empty(), null, Pagination.of(1)));

        // then
        assertThat(page.content()).hasSize(1);
        assertThat(page.hasNext()).isTrue();
    }

    @ParameterizedTest
    @CsvSource({
            "INITIALIZED, PENDING", "AUTHORIZED, PENDING", "UNKNOWN, PENDING",
            "CAPTURED, COMPLETED", "SETTLEMENT_PENDING, COMPLETED", "SETTLED, COMPLETED",
            "COMPLETED, COMPLETED", "SETTLEMENT_FAILED, COMPLETED",
            "FAILED, FAILED", "AUTHORIZATION_FAILED, FAILED", "CAPTURE_FAILED, FAILED",
            "REVERSED, REFUNDED"})
    void should_show_every_lifecycle_state_as_the_status_the_customer_understands(String state, CustomerStatus shown) {
        // given
        transactions.give(deposit(state));

        // when
        TransactionSummary summary = readOnly();

        // then
        assertThat(summary.status()).isEqualTo(shown);
    }

    @Test
    void should_refuse_a_row_whose_state_the_domain_does_not_know() {
        // given
        transactions.give(deposit("LOST_IN_TRANSIT"));

        // when
        Throwable thrown = catchThrowable(() -> read(HistoryFilter.empty()));

        // then
        assertThat(thrown)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("LOST_IN_TRANSIT");
    }

    @Test
    void should_sign_every_kind_by_the_side_of_the_wallet_it_is_on() {
        // given
        transactions.give(deposit("COMPLETED"), withdrawal(), transferToOther(),
                row(TransactionType.P2P_TRANSFER, OTHER_WALLET, WALLET, "COMPLETED", PaymentMethod.WALLET,
                        "+237", "699887766"));

        // when
        PageResult<TransactionSummary> page = read(HistoryFilter.empty());

        // then
        assertThat(page.content())
                .extracting(TransactionSummary::kind, summary -> summary.signedAmount().signum())
                .containsExactlyInAnyOrder(
                        tuple(TransactionKind.DEPOSIT, 1),
                        tuple(TransactionKind.WITHDRAWAL, -1),
                        tuple(TransactionKind.TRANSFER_SENT, -1),
                        tuple(TransactionKind.TRANSFER_RECEIVED, 1));
    }

    @Test
    void should_name_no_counterpart_when_only_the_number_is_missing() {
        // given
        transactions.give(row(TransactionType.P2P_TRANSFER, WALLET, OTHER_WALLET, "COMPLETED", PaymentMethod.WALLET,
                "+237", null));

        // when
        TransactionSummary summary = readOnly();

        // then
        assertThat(summary.counterpart()).isNull();
    }

    @Test
    void should_accept_a_window_open_on_one_side() {
        // given
        HistoryFilter onlyAStart = new HistoryFilter(null, null, LocalDate.of(2026, 10, 1), null);
        HistoryFilter onlyAnEnd = new HistoryFilter(null, null, null, LocalDate.of(2026, 10, 1));

        // when
        read(onlyAStart);
        HistoryCriteria fromAStart = transactions.lastCriteria();
        read(onlyAnEnd);
        HistoryCriteria fromAnEnd = transactions.lastCriteria();

        // then
        assertThat(fromAStart.until()).isNull();
        assertThat(fromAnEnd.from()).isNull();
    }

    @Test
    void should_refuse_a_query_without_a_customer_a_filter_or_a_page() {
        // given
        HistoryFilter filter = HistoryFilter.empty();
        Pagination page = Pagination.firstPage();

        // when
        Throwable noCustomer = catchThrowable(() -> new TransactionHistoryQuery(null, filter, null, page));
        Throwable noFilter = catchThrowable(() -> new TransactionHistoryQuery(CUSTOMER, null, null, page));
        Throwable noPage = catchThrowable(() -> new TransactionHistoryQuery(CUSTOMER, filter, null, null));

        // then
        assertThat(noCustomer).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Customer");
        assertThat(noFilter).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Filter");
        assertThat(noPage).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Pagination");
    }

    @Test
    void should_refuse_a_cursor_missing_one_of_its_two_parts() {
        // given
        Id item = new Id("trx-1");

        // when
        Throwable noInstant = catchThrowable(() -> new HistoryCursor(null, item));
        Throwable noItem = catchThrowable(() -> new HistoryCursor(NOW, null));

        // then
        assertThat(noInstant).isInstanceOf(IllegalArgumentException.class);
        assertThat(noItem).isInstanceOf(IllegalArgumentException.class);
    }
}
