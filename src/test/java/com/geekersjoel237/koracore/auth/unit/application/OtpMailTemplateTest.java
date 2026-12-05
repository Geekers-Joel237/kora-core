package com.geekersjoel237.koracore.auth.unit.application;

import com.geekersjoel237.koracore.auth.domain.enums.OtpPurpose;
import com.geekersjoel237.koracore.auth.ports.out.otp.OtpMailTemplate;
import com.geekersjoel237.koracore.shared.ports.out.mail.Mail;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class OtpMailTemplateTest {

    private static final Duration FIVE_MINUTES = Duration.ofMinutes(5);

    private static String bodyFor(Duration validity) {
        return OtpMailTemplate.compose("a@kora.test", "111111", OtpPurpose.LOGIN, validity).body();
    }

    @Test
    void should_put_the_code_in_the_body() {
        // given
        String code = "483920";

        // when
        Mail mail = OtpMailTemplate.compose("joel@kora.test", code, OtpPurpose.LOGIN, FIVE_MINUTES);

        // then
        assertThat(mail.body()).contains(code);
    }

    @Test
    void should_address_the_mail_to_the_customer() {
        // given
        String customer = "joel@kora.test";

        // when
        Mail mail = OtpMailTemplate.compose(customer, "483920", OtpPurpose.LOGIN, FIVE_MINUTES);

        // then
        assertThat(mail.to()).isEqualTo(customer);
    }

    @Test
    void should_say_why_it_was_sent_in_the_subject() {
        // given
        String to = "a@kora.test";

        // when
        Mail registration = OtpMailTemplate.compose(to, "111111", OtpPurpose.REGISTRATION, FIVE_MINUTES);
        Mail login = OtpMailTemplate.compose(to, "111111", OtpPurpose.LOGIN, FIVE_MINUTES);

        // then
        assertThat(registration.subject()).isEqualTo("Kora — verify your account");
        assertThat(login.subject()).isEqualTo("Kora — login verification");
    }

    @Test
    void should_state_the_validity_it_was_given() {
        // given
        Duration five = Duration.ofMinutes(5);
        Duration ten = Duration.ofMinutes(10);

        // when
        String fiveMinutes = bodyFor(five);
        String tenMinutes = bodyFor(ten);

        // then
        assertThat(fiveMinutes).contains("5 minutes");
        assertThat(tenMinutes).contains("10 minutes");
    }

    @Test
    void should_not_say_minutes_for_a_single_minute() {
        // given
        Duration oneMinute = Duration.ofMinutes(1);

        // when
        String body = bodyFor(oneMinute);

        // then
        assertThat(body).contains("1 minute").doesNotContain("1 minutes");
    }

    @Test
    void should_fall_back_to_seconds_for_a_short_window() {
        // given
        Duration thirtySeconds = Duration.ofSeconds(30);

        // when
        String body = bodyFor(thirtySeconds);

        // then
        assertThat(body).contains("30 seconds");
    }

    @Test
    void should_warn_against_sharing_it() {
        // given
        Duration validity = FIVE_MINUTES;

        // when
        String body = bodyFor(validity);

        // then
        assertThat(body).containsIgnoringCase("do not share");
    }
}
