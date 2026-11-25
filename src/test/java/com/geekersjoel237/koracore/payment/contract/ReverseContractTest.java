// package com.geekersjoel237.koracore.payment.contract;
//
// import com.geekersjoel237.koracore.payment.adapters.in.rest.api.reverse.ReverseAction;
// import com.geekersjoel237.koracore.payment.application.command.reversePayment.ReversePaymentCommand;
// import com.geekersjoel237.koracore.payment.application.command.reversePayment.ReversePaymentResult;
// import com.geekersjoel237.koracore.payment.domain.exception.AccountNotFoundException;
// import com.geekersjoel237.koracore.payment.domain.exception.InsufficientFundsException;
// import com.geekersjoel237.koracore.payment.domain.exception.InvalidStateTransitionException;
// import com.geekersjoel237.koracore.payment.domain.exception.PaymentProviderException;
// import com.geekersjoel237.koracore.payment.domain.model.state.TransactionState;
// import com.geekersjoel237.koracore.shared.application.cqrs.CommandReplayedException;
// import com.geekersjoel237.koracore.shared.application.transaction.RetryExhaustedException;
// import com.geekersjoel237.koracore.shared.contract.ContractTest;
// import com.geekersjoel237.koracore.shared.contract.ContractTokens;
// import com.geekersjoel237.koracore.shared.contract.ProgrammableCommandBus;
// import com.geekersjoel237.koracore.shared.domain.vo.Amount;
// import com.geekersjoel237.koracore.shared.domain.vo.Id;
// import org.junit.jupiter.api.BeforeEach;
// import org.junit.jupiter.api.Test;
// import org.springframework.beans.factory.annotation.Autowired;
// import org.springframework.test.web.servlet.assertj.MockMvcTester;
// import org.springframework.test.web.servlet.assertj.MvcTestResult;
//
// import java.math.BigDecimal;
//
// import static com.geekersjoel237.koracore.shared.contract.ContractRequests.CORRELATION_ID;
// import static com.geekersjoel237.koracore.shared.contract.ContractRequests.post;
// import static com.geekersjoel237.koracore.shared.contract.ContractSnapshot.assertMatches;
// import static org.assertj.core.api.Assertions.assertThat;
//
// @ContractTest(ReverseAction.class)
// class ReverseContractTest {
//
//     private static final String TX_ID = "55555555-5555-5555-5555-555555555555";
//     private static final String VALID = """
//             {"reason": "customer dispute"}
//             """;
//
//     @Autowired
//     private MockMvcTester mvc;
//
//     @Autowired
//     private ProgrammableCommandBus bus;
//
//     @Autowired
//     private ContractTokens tokens;
//
//     @BeforeEach
//     void reset() {
//         bus.reset();
//     }
//
//     @Test
//     void a_reversed_payment_answers_200_with_the_transaction() {
//         bus.answer(ReversePaymentCommand.class, command -> result("REVERSED"));
//
//         assertMatches("admin/reverse/200-reversed", reverse(tokens.admin(), VALID));
//     }
//
//     @Test
//     void a_reversal_whose_provider_did_not_answer_answers_200_unknown() {
//         bus.answer(ReversePaymentCommand.class, command -> result("UNKNOWN"));
//
//         assertMatches("admin/reverse/200-unknown", reverse(tokens.admin(), VALID));
//     }
//
//     @Test
//     void the_request_reaches_the_use_case_as_the_operator_s_command() {
//         bus.answer(ReversePaymentCommand.class, command -> result("REVERSED"));
//
//         reverse(tokens.admin(), """
//                 {"actorId": "someone-else", "actorRole": "SUPERVISOR", "reason": "customer dispute"}
//                 """);
//
//         ReversePaymentCommand command = bus.lastDispatched(ReversePaymentCommand.class);
//         assertThat(command.transactionId()).isEqualTo(new Id(TX_ID));
//         assertThat(command.actorId())
//                 .describedAs("the operator is the token's subject, whatever the body claims")
//                 .isEqualTo(new Id(ContractTokens.ADMIN_ID));
//         assertThat(command.reason()).isEqualTo("customer dispute");
//         assertThat(command.correlationId()).isEqualTo(new Id(CORRELATION_ID));
//     }
//
//     @Test
//     void a_missing_reason_is_a_400_naming_the_field() {
//         assertMatches("admin/reverse/400-reason-missing", reverse(tokens.admin(), "{}"));
//     }
//
//     @Test
//     void no_token_is_a_401_unauthenticated() {
//         assertMatches("admin/reverse/401-no-token", reverse(null, VALID));
//     }
//
//     @Test
//     void a_customer_cannot_reverse_a_payment() {
//         assertMatches("admin/reverse/403-customer-token", reverse(tokens.customer(), VALID));
//     }
//
//     @Test
//     void an_unknown_transaction_is_a_404() {
//         bus.fail(ReversePaymentCommand.class, new AccountNotFoundException("Transaction not found: " + TX_ID));
//
//         assertMatches("admin/reverse/404-transaction-not-found", reverse(tokens.admin(), VALID));
//     }
//
//     @Test
//     void a_replayed_reversal_is_a_409() {
//         bus.fail(ReversePaymentCommand.class, new CommandReplayedException(new Id(CORRELATION_ID)));
//
//         assertMatches("admin/reverse/409-replayed", reverse(tokens.admin(), VALID));
//     }
//
//     @Test
//     void a_payment_already_reversed_is_a_422() {
//         bus.fail(ReversePaymentCommand.class,
//                 new InvalidStateTransitionException(TransactionState.REVERSED, TransactionState.REVERSED));
//
//         assertMatches("admin/reverse/422-invalid-state", reverse(tokens.admin(), VALID));
//     }
//
//     @Test
//     void a_reversal_that_would_take_back_held_funds_is_a_422() {
//         bus.fail(ReversePaymentCommand.class,
//                 new InsufficientFundsException("Insufficient funds: available 0 XAF, required 5000 XAF"));
//
//         assertMatches("admin/reverse/422-insufficient-funds", reverse(tokens.admin(), VALID));
//     }
//
//     @Test
//     void a_reversal_refused_by_the_provider_is_a_502() {
//         bus.fail(ReversePaymentCommand.class, new PaymentProviderException("Provider refused the reversal"));
//
//         assertMatches("admin/reverse/502-provider-refusal", reverse(tokens.admin(), VALID));
//     }
//
//     @Test
//     void a_reversal_whose_retries_ran_out_is_a_503() {
//         bus.fail(ReversePaymentCommand.class,
//                 new RetryExhaustedException("Concurrent update failed after 5 attempts", new IllegalStateException()));
//
//         assertMatches("admin/reverse/503-retries-exhausted", reverse(tokens.admin(), VALID));
//     }
//
//     private MvcTestResult reverse(String token, String body) {
//         return post(mvc, "/admin/payments/" + TX_ID + "/reverse", token, body);
//     }
//
//     private static ReversePaymentResult result(String state) {
//         return new ReversePaymentResult(TX_ID, "TRX-20261125-B4E02D3E", state,
//                 Amount.of(new BigDecimal("5000"), "XAF"));
//     }
// }
