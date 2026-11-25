package com.geekersjoel237.koracore.payment.contract;

import com.geekersjoel237.koracore.auth.domain.exception.PinValidationException;
import com.geekersjoel237.koracore.payment.adapters.in.rest.api.cashOut.CashOutAction;
import com.geekersjoel237.koracore.payment.application.command.cashOut.CashOutCommand;
import com.geekersjoel237.koracore.payment.application.command.cashOut.CashOutResult;
import com.geekersjoel237.koracore.payment.domain.enums.PaymentMethod;
import com.geekersjoel237.koracore.payment.domain.exception.AccountNotFoundException;
import com.geekersjoel237.koracore.payment.domain.exception.InsufficientFundsException;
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

import static com.geekersjoel237.koracore.shared.contract.ContractSnapshot.assertMatches;
import static com.geekersjoel237.koracore.shared.contract.ContractRequests.CORRELATION_ID;
import static com.geekersjoel237.koracore.shared.contract.ContractRequests.post;
import static org.assertj.core.api.Assertions.assertThat;

@ContractTest(CashOutAction.class)
class CashOutContractTest {

    private static final String VALID = """
            {"rawPin": "1234", "amount": 5000, "currency": "XAF", "paymentMethod": "MOMO"}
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
    void should_answer_200_with_the_transaction_of_a_completed_cash_out() {
        // given
        bus.answer(CashOutCommand.class, command -> result("COMPLETED"));

        // when
        MvcTestResult response = cashOut(tokens.customer(), VALID);

        // then
        assertMatches("payment/cash-out/200-completed", response);
    }

    @Test
    void should_reach_the_use_case_as_the_caller_s_command() {
        // given
        bus.answer(CashOutCommand.class, command -> result("COMPLETED"));

        // when
        cashOut(tokens.customer(), VALID);

        // then
        CashOutCommand command = bus.lastDispatched(CashOutCommand.class);
        assertThat(command.customerId()).isEqualTo(new Id(ContractTokens.CUSTOMER_ID));
        assertThat(command.correlationId()).isEqualTo(new Id(CORRELATION_ID));
        assertThat(command.amount()).isEqualTo(new Amount(new BigDecimal("5000"), "XAF"));
        assertThat(command.paymentMethod()).isEqualTo(PaymentMethod.MOBILE_MONEY);
    }

    @Test
    void should_answer_200_in_state_unknown_when_the_provider_outcome_is_unknown() {
        // given
        bus.answer(CashOutCommand.class, command -> result("UNKNOWN"));

        // when
        MvcTestResult response = cashOut(tokens.customer(), VALID);

        // then
        assertMatches("payment/cash-out/200-unknown", response);
    }

    @Test
    void should_answer_400_naming_the_field_for_an_amount_below_one() {
        // given
        String contract = "payment/cash-out/400-amount-below-minimum";

        // when
        MvcTestResult response = cashOut(tokens.customer(), """
                {"rawPin": "1234", "amount": 0, "currency": "XAF", "paymentMethod": "MOMO"}
                """);

        // then
        assertMatches(contract, response);
    }

    @Test
    void should_answer_400_naming_the_field_for_a_currency_that_is_not_three_letters() {
        // given
        String contract = "payment/cash-out/400-currency-not-iso";

        // when
        MvcTestResult response = cashOut(tokens.customer(), """
                {"rawPin": "1234", "amount": 5000, "currency": "XA", "paymentMethod": "MOMO"}
                """);

        // then
        assertMatches(contract, response);
    }

    @Test
    void should_answer_400_for_an_unknown_payment_method() {
        // given
        String contract = "payment/cash-out/400-unknown-payment-method";

        // when
        MvcTestResult response = cashOut(tokens.customer(), """
                {"rawPin": "1234", "amount": 5000, "currency": "XAF", "paymentMethod": "BITCOIN"}
                """);

        // then
        assertMatches(contract, response);
    }

    @Test
    void should_answer_400_for_a_body_that_is_not_json() {
        // given
        String contract = "payment/cash-out/400-malformed-body";

        // when
        MvcTestResult response = cashOut(tokens.customer(), "{\"amount\": ");

        // then
        assertMatches(contract, response);
    }

    @Test
    void should_answer_401_unauthenticated_without_a_token() {
        // given
        String contract = "payment/cash-out/401-no-token";

        // when
        MvcTestResult response = cashOut(null, VALID);

        // then
        assertMatches(contract, response);
    }

    @Test
    void should_answer_401_unauthenticated_for_an_unreadable_token() {
        // given
        String contract = "payment/cash-out/401-invalid-token";

        // when
        MvcTestResult response = cashOut("not-a-token", VALID);

        // then
        assertMatches(contract, response);
    }

    @Test
    void should_not_accept_a_refresh_token_as_an_access_token() {
        // given
        String contract = "payment/cash-out/401-refresh-token";

        // when
        MvcTestResult response = cashOut(tokens.customerRefreshToken(), VALID);

        // then
        assertMatches(contract, response);
    }

    @Test
    void should_answer_401_invalid_pin_not_unauthenticated_for_a_wrong_pin() {
        // given
        bus.fail(CashOutCommand.class, new PinValidationException("Invalid PIN"));

        // when
        MvcTestResult response = cashOut(tokens.customer(), VALID);

        // then
        assertMatches("payment/cash-out/401-wrong-pin", response);
    }

    @Test
    void should_answer_403_to_an_operator_cashing_out_a_customer_wallet() {
        // given
        String contract = "payment/cash-out/403-admin-token";

        // when
        MvcTestResult response = cashOut(tokens.admin(), VALID);

        // then
        assertMatches(contract, response);
    }

    @Test
    void should_answer_404_when_the_wallet_does_not_exist() {
        // given
        bus.fail(CashOutCommand.class, new AccountNotFoundException("Account not found for customer"));

        // when
        MvcTestResult response = cashOut(tokens.customer(), VALID);

        // then
        assertMatches("payment/cash-out/404-account-not-found", response);
    }

    @Test
    void should_answer_409_to_a_replayed_command() {
        // given
        bus.fail(CashOutCommand.class, new CommandReplayedException(new Id(CORRELATION_ID)));

        // when
        MvcTestResult response = cashOut(tokens.customer(), VALID);

        // then
        assertMatches("payment/cash-out/409-replayed", response);
    }

    @Test
    void should_answer_422_for_insufficient_funds() {
        // given
        bus.fail(CashOutCommand.class, new InsufficientFundsException("Insufficient funds"));

        // when
        MvcTestResult response = cashOut(tokens.customer(), VALID);

        // then
        assertMatches("payment/cash-out/422-insufficient-funds", response);
    }

    @Test
    void should_answer_502_when_the_provider_refuses() {
        // given
        bus.fail(CashOutCommand.class, new PaymentProviderException("Provider refused the debit"));

        // when
        MvcTestResult response = cashOut(tokens.customer(), VALID);

        // then
        assertMatches("payment/cash-out/502-provider-refusal", response);
    }

    @Test
    void should_answer_503_when_the_retries_are_exhausted() {
        // given
        bus.fail(CashOutCommand.class, new RetryExhaustedException("Retries exhausted", new RuntimeException()));

        // when
        MvcTestResult response = cashOut(tokens.customer(), VALID);

        // then
        assertMatches("payment/cash-out/503-retries-exhausted", response);
    }

    private MvcTestResult cashOut(String token, String body) {
        return post(mvc, "/payments/cash-out", token, body);
    }

    private static CashOutResult result(String state) {
        return new CashOutResult(
                "44444444-4444-4444-4444-444444444444",
                "TRX-20261119-A3F91C2D",
                state,
                new Amount(new BigDecimal("5000"), "XAF"));
    }
}
