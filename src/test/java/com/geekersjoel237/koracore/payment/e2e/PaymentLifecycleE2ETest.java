package com.geekersjoel237.koracore.payment.e2e;

import com.geekersjoel237.koracore.shared.e2e.AbstractE2ETest;
import com.geekersjoel237.koracore.shared.domain.vo.Id;
import com.geekersjoel237.koracore.payment.adapters.in.rest.api.cashIn.CashInRequest;
import com.geekersjoel237.koracore.payment.adapters.in.rest.api.cashOut.CashOutRequest;
import com.geekersjoel237.koracore.payment.adapters.in.rest.api.shared.TransactionResponse;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentLifecycleE2ETest extends AbstractE2ETest {

    private static final String EMAIL     = "lifecycle@example.com";
    private static final String FULL_NAME = "Lifecycle User";
    private static final String PREFIX    = "+237";
    private static final String PHONE     = "690000099";
    private static final String PIN       = "4321";
    private static final BigDecimal AMOUNT   = new BigDecimal("10000");
    private static final String CURRENCY = "XAF";
    private static final String METHOD   = "ORANGE_MONEY";

    @Test
    void should_return_completed_on_successful_cash_in() {
        // given
        SetupData ctx = setupCustomerWithAccount(EMAIL, FULL_NAME, PREFIX, PHONE, PIN);

        // when
        ResponseEntity<TransactionResponse> resp = postWithToken(
                "/payments/cash-in",
                new CashInRequest(PIN, AMOUNT, CURRENCY, METHOD),
                ctx.tokens().accessToken(),
                TransactionResponse.class);

        // then
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        TransactionResponse tx = resp.getBody();
        assertThat(tx).isNotNull();
        assertThat(tx.transactionId()).isNotBlank();
        assertThat(tx.state()).isEqualTo("COMPLETED");
        assertThat(tx.amount()).isEqualByComparingTo(AMOUNT);
    }

    @Test
    void should_return_422_when_insufficient_funds() {
        // given
        SetupData ctx = setupCustomerWithAccount(EMAIL, FULL_NAME, PREFIX, PHONE, PIN);

        // when
        ResponseEntity<String> resp = postWithToken(
                "/payments/cash-out",
                new CashOutRequest(PIN, AMOUNT, CURRENCY, METHOD),
                ctx.tokens().accessToken(),
                String.class);

        // then
        assertThat(resp.getStatusCode().value()).isEqualTo(422);
    }

    @Test
    void should_return_401_when_wrong_pin() {
        // given
        SetupData ctx = setupCustomerWithAccount(EMAIL, FULL_NAME, PREFIX, PHONE, PIN);

        // when
        ResponseEntity<String> resp = postWithToken(
                "/payments/cash-in",
                new CashInRequest("0000", AMOUNT, CURRENCY, METHOD),
                ctx.tokens().accessToken(),
                String.class);

        // then
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void should_return_403_when_admin_token_used_on_payments_endpoint() {
        // given
        String adminToken = accessTokenFor(Id.generate().value(), "ADMIN");

        // when
        ResponseEntity<String> resp = postWithToken(
                "/payments/cash-in",
                new CashInRequest("irrelevant", AMOUNT, CURRENCY, METHOD),
                adminToken,
                String.class);

        // then
        assertThat(resp.getStatusCode())
                .describedAs("cash-in requires ROLE_CUSTOMER")
                .isEqualTo(HttpStatus.FORBIDDEN);
    }
}
