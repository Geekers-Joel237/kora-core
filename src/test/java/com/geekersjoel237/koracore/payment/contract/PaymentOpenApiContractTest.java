package com.geekersjoel237.koracore.payment.contract;

import com.geekersjoel237.koracore.payment.adapters.in.rest.api.balance.BalanceAction;
import com.geekersjoel237.koracore.payment.adapters.in.rest.api.cashIn.CashInAction;
import com.geekersjoel237.koracore.payment.adapters.in.rest.api.cashOut.CashOutAction;
import com.geekersjoel237.koracore.payment.adapters.in.rest.api.history.HistoryAction;
import com.geekersjoel237.koracore.payment.adapters.in.rest.api.transfer.TransferAction;
import com.geekersjoel237.koracore.payment.config.PaymentOpenApiConfiguration;
import com.geekersjoel237.koracore.shared.config.OpenApiConfiguration;
import com.geekersjoel237.koracore.shared.contract.ContractTest;
import org.junit.jupiter.api.Test;
import org.springdoc.core.configuration.SpringDocConfiguration;
import org.springdoc.core.properties.SpringDocConfigProperties;
import org.springdoc.webmvc.core.configuration.SpringDocWebMvcConfiguration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import tools.jackson.databind.JsonNode;

import java.nio.file.Path;

import static com.geekersjoel237.koracore.shared.contract.OpenApiContracts.declared;
import static com.geekersjoel237.koracore.shared.contract.OpenApiContracts.observed;
import static com.geekersjoel237.koracore.shared.contract.ContractRequests.get;
import static com.geekersjoel237.koracore.shared.contract.ContractSnapshot.ROOT;
import static com.geekersjoel237.koracore.shared.contract.ContractSnapshot.approve;
import static com.geekersjoel237.koracore.shared.contract.ContractSnapshot.body;
import static org.assertj.core.api.Assertions.assertThat;

@ContractTest({CashInAction.class, CashOutAction.class, TransferAction.class, BalanceAction.class, HistoryAction.class})
@Import({PaymentQueryDoubles.class, OpenApiConfiguration.class, PaymentOpenApiConfiguration.class})
@ImportAutoConfiguration({SpringDocConfiguration.class, SpringDocConfigProperties.class, SpringDocWebMvcConfiguration.class})
class PaymentOpenApiContractTest {

    private static final Path PUBLISHED = Path.of("api-contract", "payments.openapi.json");
    private static final Path PAYMENT_CONTRACTS = ROOT.resolve("payment");

    @Autowired
    private MockMvcTester mvc;

    @Test
    void should_publish_the_committed_specification() {
        // given
        var committed = PUBLISHED;

        // when
        JsonNode published = specification();

        // then
        approve(committed, published);
    }

    @Test
    void should_declare_every_response_the_contracts_observe_and_nothing_else() {
        // given
        JsonNode specification = specification();

        // when
        var declared = declared(specification);
        var observed = observed(PAYMENT_CONTRACTS, specification);

        // then
        assertThat(declared).isEqualTo(observed);
    }

    private JsonNode specification() {
        return body(get(mvc, "/v3/api-docs", null));
    }
}
