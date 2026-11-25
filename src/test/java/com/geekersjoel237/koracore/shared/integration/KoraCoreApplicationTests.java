package com.geekersjoel237.koracore.shared.integration;

import com.geekersjoel237.koracore.KoraCoreApplication;
import com.geekersjoel237.koracore.shared.e2e.TestMailConfig;
import com.geekersjoel237.koracore.shared.integration.persistence.KoraPostgres;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestMailConfig.class)
class KoraCoreApplicationTests {

    static final PostgreSQLContainer<?> POSTGRES = KoraPostgres.start();

    @Autowired
    private ApplicationContext context;

    @DynamicPropertySource
    static void overridePostgresProperties(DynamicPropertyRegistry registry) {
        KoraPostgres.register(POSTGRES, registry);
    }

    @Test
    void should_start_the_application_context() {
        // given
        Class<KoraCoreApplication> application = KoraCoreApplication.class;

        // when
        KoraCoreApplication started = context.getBean(application);

        // then
        assertThat(started).isNotNull();
    }
}
