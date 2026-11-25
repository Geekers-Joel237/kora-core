// package com.geekersjoel237.koracore.payment.contract;
//
// import com.geekersjoel237.koracore.payment.adapters.in.rest.api.reverse.ReverseAction;
// import com.geekersjoel237.koracore.shared.config.OpenApiConfiguration;
// import com.geekersjoel237.koracore.shared.contract.ContractTest;
// import org.junit.jupiter.api.Test;
// import org.springdoc.core.configuration.SpringDocConfiguration;
// import org.springdoc.core.properties.SpringDocConfigProperties;
// import org.springdoc.webmvc.core.configuration.SpringDocWebMvcConfiguration;
// import org.springframework.beans.factory.annotation.Autowired;
// import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
// import org.springframework.context.annotation.Import;
// import org.springframework.test.web.servlet.assertj.MockMvcTester;
// import tools.jackson.databind.JsonNode;
//
// import java.nio.file.Path;
//
// import static com.geekersjoel237.koracore.shared.contract.ContractRequests.get;
// import static com.geekersjoel237.koracore.shared.contract.ContractSnapshot.ROOT;
// import static com.geekersjoel237.koracore.shared.contract.ContractSnapshot.approve;
// import static com.geekersjoel237.koracore.shared.contract.ContractSnapshot.body;
// import static com.geekersjoel237.koracore.shared.contract.OpenApiContracts.declared;
// import static com.geekersjoel237.koracore.shared.contract.OpenApiContracts.observed;
// import static org.assertj.core.api.Assertions.assertThat;
//
// @ContractTest(ReverseAction.class)
// @Import(OpenApiConfiguration.class)
// @ImportAutoConfiguration({SpringDocConfiguration.class, SpringDocConfigProperties.class, SpringDocWebMvcConfiguration.class})
// class AdminOpenApiContractTest {
//
//     private static final Path PUBLISHED = Path.of("api-contract", "admin.openapi.json");
//     private static final Path ADMIN_CONTRACTS = ROOT.resolve("admin");
//
//     @Autowired
//     private MockMvcTester mvc;
//
//     @Test
//     void the_published_specification_is_the_committed_one() {
//         approve(PUBLISHED, specification());
//     }
//
//     @Test
//     void every_response_the_contracts_observe_is_declared_and_nothing_else() {
//         JsonNode specification = specification();
//         assertThat(declared(specification)).isEqualTo(observed(ADMIN_CONTRACTS, specification));
//     }
//
//     private JsonNode specification() {
//         return body(get(mvc, "/v3/api-docs", null));
//     }
// }
