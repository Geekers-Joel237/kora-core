package com.geekersjoel237.koracore.payment.contract;

import com.geekersjoel237.koracore.auth.domain.exception.PinValidationException;
import com.geekersjoel237.koracore.payment.adapters.in.rest.api.cashIn.CashInAction;
import com.geekersjoel237.koracore.payment.application.command.cashIn.CashInCommand;
import com.geekersjoel237.koracore.payment.application.command.cashIn.CashInResult;
import com.geekersjoel237.koracore.payment.domain.enums.PaymentMethod;
import com.geekersjoel237.koracore.payment.domain.exception.AccountBlockedException;
import com.geekersjoel237.koracore.payment.domain.exception.AccountNotFoundException;
import com.geekersjoel237.koracore.payment.domain.exception.PaymentProviderException;
import com.geekersjoel237.koracore.shared.application.cqrs.CommandReplayedException;
import com.geekersjoel237.koracore.shared.application.transaction.RetryExhaustedException;
import com.geekersjoel237.koracore.shared.contract.ContractTest;
import com.geekersjoel237.koracore.shared.contract.ContractTokens;
import com.geekersjoel237.koracore.shared.contract.ProgrammableCommandBus;
import com.geekersjoel237.koracore.shared.domain.vo.Amount;
import com.geekersjoel237.koracore.shared.domain.vo.Id;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.math.BigDecimal;

import static com.geekersjoel237.koracore.shared.contract.ContractRequests.CORRELATION_ID;
import static com.geekersjoel237.koracore.shared.contract.ContractRequests.post;
import static com.geekersjoel237.koracore.shared.contract.ContractSnapshot.assertMatches;
import static org.assertj.core.api.Assertions.assertThat;

@ContractTest(CashInAction.class)
class CashInContractTest {

    private static final String VALID = """
            {"rawPin": "1234", "amount": 5000, "currency": "XAF", "paymentMethod": "OM"}
            """;

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private ProgrammableCommandBus bus;

    @Autowired
    private ContractTokens tokens;

    @BeforeEach
    void reset() {
        bus.reset();
    }

    @Test
    void should_answer_200_with_the_transaction_of_a_completed_cash_in() {
        // given
        bus.answer(CashInCommand.class, command -> result("COMPLETED"));

        // when
        MvcTestResult response = cashIn(tokens.customer(), VALID);

        // then
        assertMatches("payment/cash-in/200-completed", response);
    }

    @Test
    void should_reach_the_use_case_as_the_caller_s_command() {
        // given
        bus.answer(CashInCommand.class, command -> result("COMPLETED"));

        // when
        cashIn(tokens.customer(), VALID);

        // then
        CashInCommand command = bus.lastDispatched(CashInCommand.class);
        assertThat(command.customerId()).isEqualTo(new Id(ContractTokens.CUSTOMER_ID));
        assertThat(command.correlationId()).isEqualTo(new Id(CORRELATION_ID));
        assertThat(command.amount()).isEqualTo(new Amount(new BigDecimal("5000"), "XAF"));
        assertThat(command.paymentMethod()).isEqualTo(PaymentMethod.ORANGE_MONEY);
    }

    @Test
    void should_answer_400_naming_the_field_for_an_amount_with_a_minor_unit() {
        // given
        String contract = "payment/cash-in/400-amount-not-whole";

        // when
        MvcTestResult response = cashIn(tokens.customer(), """
                {"rawPin": "1234", "amount": 5000.5, "currency": "XAF", "paymentMethod": "OM"}
                """);

        // then
        assertMatches(contract, response);
    }

    @Test
    void should_answer_400_naming_the_field_for_a_missing_pin() {
        // given
        String contract = "payment/cash-in/400-pin-missing";

        // when
        MvcTestResult response = cashIn(tokens.customer(), """
                {"amount": 5000, "currency": "XAF", "paymentMethod": "OM"}
                """);

        // then
        assertMatches(contract, response);
    }

    @Test
    void should_answer_401_unauthenticated_without_a_token() {
        // given
        String contract = "payment/cash-in/401-no-token";

        // when
        MvcTestResult response = cashIn(null, VALID);

        // then
        assertMatches(contract, response);
    }

    @Test
    void should_answer_401_invalid_pin_for_a_wrong_pin() {
        // given
        bus.fail(CashInCommand.class, new PinValidationException("Invalid PIN"));

        // when
        MvcTestResult response = cashIn(tokens.customer(), VALID);

        // then
        assertMatches("payment/cash-in/401-wrong-pin", response);
    }

    @Test
    void should_answer_403_to_an_operator_cashing_in_to_a_customer_wallet() {
        // given
        String contract = "payment/cash-in/403-admin-token";

        // when
        MvcTestResult response = cashIn(tokens.admin(), VALID);

        // then
        assertMatches(contract, response);
    }

    @Test
    void should_answer_404_when_the_wallet_does_not_exist() {
        // given
        bus.fail(CashInCommand.class, new AccountNotFoundException("Account not found for customer"));

        // when
        MvcTestResult response = cashIn(tokens.customer(), VALID);

        // then
        assertMatches("payment/cash-in/404-account-not-found", response);
    }

    @Test
    void should_answer_409_to_a_replayed_command() {
        // given
        bus.fail(CashInCommand.class, new CommandReplayedException(new Id(CORRELATION_ID)));

        // when
        MvcTestResult response = cashIn(tokens.customer(), VALID);

        // then
        assertMatches("payment/cash-in/409-replayed", response);
    }

    @Test
    void should_answer_422_for_a_blocked_wallet() {
        // given
        bus.fail(CashInCommand.class, new AccountBlockedException("Account is blocked"));

        // when
        MvcTestResult response = cashIn(tokens.customer(), VALID);

        // then
        assertMatches("payment/cash-in/422-account-blocked", response);
    }

    @Test
    void should_answer_502_when_the_provider_refuses() {
        // given
        bus.fail(CashInCommand.class, new PaymentProviderException("Provider refused the credit"));

        // when
        MvcTestResult response = cashIn(tokens.customer(), VALID);

        // then
        assertMatches("payment/cash-in/502-provider-refusal", response);
    }

    @Test
    void should_answer_503_when_the_retries_are_exhausted() {
        // given
        bus.fail(CashInCommand.class, new RetryExhaustedException("Retries exhausted", new RuntimeException()));

        // when
        MvcTestResult response = cashIn(tokens.customer(), VALID);

        // then
        assertMatches("payment/cash-in/503-retries-exhausted", response);
    }

    private MvcTestResult cashIn(String token, String body) {
        return post(mvc, "/payments/cash-in", token, body);
    }

    private static CashInResult result(String state) {
        return new CashInResult(
                "55555555-5555-5555-5555-555555555555",
                "TRX-20261119-B4E02D3E",
                state,
                new Amount(new BigDecimal("5000"), "XAF"));
    }
}
