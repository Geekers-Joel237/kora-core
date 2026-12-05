package com.geekersjoel237.koracore.payment.contract;

import com.geekersjoel237.koracore.payment.adapters.in.rest.api.balance.BalanceAction;
import com.geekersjoel237.koracore.payment.application.query.balance.BalanceResult;
import com.geekersjoel237.koracore.payment.domain.exception.AccountNotFoundException;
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

import static com.geekersjoel237.koracore.shared.contract.ContractRequests.get;
import static com.geekersjoel237.koracore.shared.contract.ContractSnapshot.assertMatches;
import static org.assertj.core.api.Assertions.assertThat;

@ContractTest(BalanceAction.class)
@Import(PaymentQueryDoubles.class)
class BalanceContractTest {

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private PaymentQueryDoubles.ProgrammableBalance balance;

    @Autowired
    private ContractTokens tokens;

    @BeforeEach
    void reset() {
        balance.reset();
    }

    @Test
    void should_answer_200_with_the_available_and_ledger_amounts() {
        // given
        balance.answer(query -> new BalanceResult(
                "77777777-7777-7777-7777-777777777777",
                "ACC-20261119-D6A24F5A",
                new Amount(new BigDecimal("15000"), "XAF"),
                new Amount(new BigDecimal("10000"), "XAF")));

        // when
        MvcTestResult response = get(mvc, "/payments/balance", tokens.customer());

        // then
        assertMatches("payment/balance/200-with-a-hold", response);
    }

    @Test
    void should_ask_for_the_balance_of_the_caller() {
        // given
        balance.answer(query -> new BalanceResult(
                "77777777-7777-7777-7777-777777777777",
                "ACC-20261119-D6A24F5A",
                new Amount(BigDecimal.ZERO, "XAF"),
                new Amount(BigDecimal.ZERO, "XAF")));

        // when
        get(mvc, "/payments/balance", tokens.customer());

        // then
        assertThat(balance.lastQuery().customerId()).isEqualTo(new Id(ContractTokens.CUSTOMER_ID));
    }

    @Test
    void should_answer_401_unauthenticated_without_a_token() {
        // given
        String contract = "payment/balance/401-no-token";

        // when
        MvcTestResult response = get(mvc, "/payments/balance", null);

        // then
        assertMatches(contract, response);
    }

    @Test
    void should_answer_403_to_an_operator_reading_a_customer_balance() {
        // given
        String contract = "payment/balance/403-admin-token";

        // when
        MvcTestResult response = get(mvc, "/payments/balance", tokens.admin());

        // then
        assertMatches(contract, response);
    }

    @Test
    void should_answer_404_when_the_wallet_does_not_exist() {
        // given
        balance.fail(new AccountNotFoundException("Account not found for customer"));

        // when
        MvcTestResult response = get(mvc, "/payments/balance", tokens.customer());

        // then
        assertMatches("payment/balance/404-account-not-found", response);
    }
}
