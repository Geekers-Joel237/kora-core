// package com.geekersjoel237.koracore.payment.e2e;
//
// import com.geekersjoel237.koracore.payment.adapters.in.rest.api.balance.BalanceResponse;
// import com.geekersjoel237.koracore.payment.adapters.in.rest.api.cashIn.CashInRequest;
// import com.geekersjoel237.koracore.payment.adapters.in.rest.api.shared.TransactionResponse;
// import com.geekersjoel237.koracore.shared.domain.vo.Id;
// import com.geekersjoel237.koracore.shared.e2e.AbstractE2ETest;
// import org.junit.jupiter.api.BeforeEach;
// import org.junit.jupiter.api.Test;
// import org.springframework.http.HttpEntity;
// import org.springframework.http.HttpHeaders;
// import org.springframework.http.HttpStatus;
// import org.springframework.http.MediaType;
// import org.springframework.http.ResponseEntity;
//
// import java.math.BigDecimal;
//
// import static org.assertj.core.api.Assertions.assertThat;
//
// class ReverseE2ETest extends AbstractE2ETest {
//
//     private static final String PIN = "4321";
//     private static final BigDecimal AMOUNT = new BigDecimal("10000");
//     private static final String DISPUTE = """
//             {"actorId": "someone-else", "reason": "customer dispute"}
//             """;
//
//     private SetupData customer;
//     private String operatorId;
//     private String operator;
//
//     @BeforeEach
//     void aCustomerWhoCashedIn() {
//         customer = setupCustomerWithAccount("reverse@example.com", "Reverse User", "+237", "690000077", PIN);
//         operatorId = Id.generate().value();
//         operator = accessTokenFor(operatorId, "ADMIN");
//     }
//
//     private String cashIn() {
//         ResponseEntity<TransactionResponse> deposit = postWithToken("/payments/cash-in",
//                 new CashInRequest(PIN, AMOUNT, "XAF", "ORANGE_MONEY"),
//                 customer.tokens().accessToken(), TransactionResponse.class);
//         assertThat(deposit.getBody()).isNotNull();
//         assertThat(deposit.getBody().state()).isEqualTo("COMPLETED");
//         return deposit.getBody().transactionId();
//     }
//
//     private <T> ResponseEntity<T> reverse(String transactionId, String token, Class<T> type) {
//         HttpHeaders headers = new HttpHeaders();
//         headers.setContentType(MediaType.APPLICATION_JSON);
//         headers.setBearerAuth(token);
//         return http.postForEntity(url("/admin/payments/" + transactionId + "/reverse"),
//                 new HttpEntity<>(DISPUTE, headers), type);
//     }
//
//     private BigDecimal balance() {
//         BalanceResponse balance = getWithToken("/payments/balance", customer.tokens().accessToken(),
//                 BalanceResponse.class).getBody();
//         assertThat(balance).isNotNull();
//         return balance.ledgerAmount();
//     }
//
//     @Test
//     void an_operator_reverses_a_completed_cash_in_and_takes_the_money_back() {
//         String transactionId = cashIn();
//         assertThat(balance()).isEqualByComparingTo(AMOUNT);
//
//         ResponseEntity<TransactionResponse> reversed = reverse(transactionId, operator, TransactionResponse.class);
//
//         assertThat(reversed.getStatusCode()).isEqualTo(HttpStatus.OK);
//         assertThat(reversed.getBody()).isNotNull();
//         assertThat(reversed.getBody().state()).isEqualTo("REVERSED");
//         assertThat(reversed.getHeaders().getFirst("X-Correlation-Id")).isNotBlank();
//         assertThat(balance()).isEqualByComparingTo(BigDecimal.ZERO);
//         assertThat(asOwner().queryForObject(
//                 "SELECT actor_id FROM trx_state_historics WHERE transaction_id = ? AND new_state = 'REVERSED'",
//                 String.class, transactionId))
//                 .describedAs("the history names the operator of the token, whatever the body claims")
//                 .isEqualTo(operatorId);
//     }
//
//     @Test
//     void a_payment_reverses_once() {
//         String transactionId = cashIn();
//         reverse(transactionId, operator, TransactionResponse.class);
//
//         ResponseEntity<String> again = reverse(transactionId, operator, String.class);
//
//         assertThat(again.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
//         assertThat(again.getBody()).contains("\"code\":\"INVALID_STATE_TRANSITION\"");
//         assertThat(balance()).isEqualByComparingTo(BigDecimal.ZERO);
//     }
//
//     @Test
//     void a_customer_cannot_reverse_a_payment() {
//         String transactionId = cashIn();
//
//         ResponseEntity<String> refused = reverse(transactionId, customer.tokens().accessToken(), String.class);
//
//         assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
//         assertThat(refused.getBody()).contains("\"code\":\"FORBIDDEN\"");
//         assertThat(balance()).isEqualByComparingTo(AMOUNT);
//     }
//
//     @Test
//     void an_unknown_transaction_cannot_be_reversed() {
//         ResponseEntity<String> refused = reverse(Id.generate().value(), operator, String.class);
//
//         assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
//     }
// }
