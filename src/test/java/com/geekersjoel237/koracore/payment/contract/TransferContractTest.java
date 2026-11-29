package com.geekersjoel237.koracore.payment.contract;

import com.geekersjoel237.koracore.auth.domain.exception.PinValidationException;
import com.geekersjoel237.koracore.payment.adapters.in.rest.api.transfer.TransferAction;
import com.geekersjoel237.koracore.payment.application.command.transfer.TransferCommand;
import com.geekersjoel237.koracore.payment.application.command.transfer.TransferResult;
import com.geekersjoel237.koracore.payment.domain.exception.AccountNotFoundException;
import com.geekersjoel237.koracore.payment.domain.exception.InsufficientFundsException;
import com.geekersjoel237.koracore.payment.domain.exception.SelfTransferException;
import com.geekersjoel237.koracore.shared.application.cqrs.CommandReplayedException;
import com.geekersjoel237.koracore.shared.application.transaction.RetryExhaustedException;
import com.geekersjoel237.koracore.shared.contract.ContractTest;
import com.geekersjoel237.koracore.shared.contract.ContractTokens;
import com.geekersjoel237.koracore.shared.contract.ProgrammableCommandBus;
import com.geekersjoel237.koracore.shared.domain.vo.Amount;
import com.geekersjoel237.koracore.shared.domain.vo.Id;
import com.geekersjoel237.koracore.shared.domain.vo.PhoneNumber;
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

@ContractTest(TransferAction.class)
class TransferContractTest {

    private static final String VALID = """
            {"rawPin": "1234", "amount": 5000, "currency": "XAF",
             "toPhonePrefix": "+237", "toPhoneNumber": "690000001"}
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
    void should_answer_200_with_the_transaction_of_a_completed_transfer() {
        // given
        bus.answer(TransferCommand.class, command -> result());

        // when
        MvcTestResult response = transfer(tokens.customer(), VALID);

        // then
        assertMatches("payment/transfer/200-completed", response);
    }

    @Test
    void should_reach_the_use_case_with_the_recipient_s_phone_number() {
        // given
        bus.answer(TransferCommand.class, command -> result());

        // when
        transfer(tokens.customer(), VALID);

        // then
        TransferCommand command = bus.lastDispatched(TransferCommand.class);
        assertThat(command.customerId()).isEqualTo(new Id(ContractTokens.CUSTOMER_ID));
        assertThat(command.correlationId()).isEqualTo(new Id(CORRELATION_ID));
        assertThat(command.amount()).isEqualTo(new Amount(new BigDecimal("5000"), "XAF"));
        assertThat(command.recipient()).isEqualTo(PhoneNumber.of("+237", "690000001"));
    }

    @Test
    void should_answer_400_naming_the_field_for_a_recipient_number_with_letters() {
        // given
        String contract = "payment/transfer/400-recipient-number-invalid";

        // when
        MvcTestResult response = transfer(tokens.customer(), """
                {"rawPin": "1234", "amount": 5000, "currency": "XAF",
                 "toPhonePrefix": "+237", "toPhoneNumber": "69000000A"}
                """);

        // then
        assertMatches(contract, response);
    }

    @Test
    void should_answer_400_naming_the_field_for_a_recipient_prefix_without_plus() {
        // given
        String contract = "payment/transfer/400-recipient-prefix-invalid";

        // when
        MvcTestResult response = transfer(tokens.customer(), """
                {"rawPin": "1234", "amount": 5000, "currency": "XAF",
                 "toPhonePrefix": "237", "toPhoneNumber": "690000001"}
                """);

        // then
        assertMatches(contract, response);
    }

    @Test
    void should_answer_401_unauthenticated_without_a_token() {
        // given
        String contract = "payment/transfer/401-no-token";

        // when
        MvcTestResult response = transfer(null, VALID);

        // then
        assertMatches(contract, response);
    }

    @Test
    void should_answer_401_invalid_pin_for_a_wrong_pin() {
        // given
        bus.fail(TransferCommand.class, new PinValidationException("Invalid PIN"));

        // when
        MvcTestResult response = transfer(tokens.customer(), VALID);

        // then
        assertMatches("payment/transfer/401-wrong-pin", response);
    }

    @Test
    void should_answer_403_to_an_operator_transferring_from_a_customer_wallet() {
        // given
        String contract = "payment/transfer/403-admin-token";

        // when
        MvcTestResult response = transfer(tokens.admin(), VALID);

        // then
        assertMatches(contract, response);
    }

    @Test
    void should_answer_404_not_422_for_an_unknown_recipient() {
        // given
        bus.fail(TransferCommand.class, new AccountNotFoundException("No wallet for +237690000001"));

        // when
        MvcTestResult response = transfer(tokens.customer(), VALID);

        // then
        assertMatches("payment/transfer/404-recipient-not-found", response);
    }

    @Test
    void should_answer_409_to_a_replayed_command() {
        // given
        bus.fail(TransferCommand.class, new CommandReplayedException(new Id(CORRELATION_ID)));

        // when
        MvcTestResult response = transfer(tokens.customer(), VALID);

        // then
        assertMatches("payment/transfer/409-replayed", response);
    }

    @Test
    void should_answer_422_for_insufficient_funds() {
        // given
        bus.fail(TransferCommand.class, new InsufficientFundsException("Insufficient funds"));

        // when
        MvcTestResult response = transfer(tokens.customer(), VALID);

        // then
        assertMatches("payment/transfer/422-insufficient-funds", response);
    }

    @Test
    void should_answer_422_to_a_transfer_to_oneself() {
        // given
        bus.fail(TransferCommand.class, new SelfTransferException("Cannot transfer to your own wallet"));

        // when
        MvcTestResult response = transfer(tokens.customer(), VALID);

        // then
        assertMatches("payment/transfer/422-self-transfer", response);
    }

    @Test
    void should_answer_503_when_the_retries_are_exhausted() {
        // given
        bus.fail(TransferCommand.class, new RetryExhaustedException("Retries exhausted", new RuntimeException()));

        // when
        MvcTestResult response = transfer(tokens.customer(), VALID);

        // then
        assertMatches("payment/transfer/503-retries-exhausted", response);
    }

    private MvcTestResult transfer(String token, String body) {
        return post(mvc, "/payments/transfer", token, body);
    }

    private static TransferResult result() {
        return new TransferResult(
                "66666666-6666-6666-6666-666666666666",
                "TRX-20261119-C5F13E4F",
                "COMPLETED",
                new Amount(new BigDecimal("5000"), "XAF"));
    }
}
