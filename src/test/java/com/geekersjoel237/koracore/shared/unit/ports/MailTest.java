package com.geekersjoel237.koracore.shared.unit.ports;

import com.geekersjoel237.koracore.shared.ports.out.mail.Mail;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class MailTest {

    @Test
    void should_refuse_a_message_with_no_recipient() {
        // given
        String recipient = "  ";

        // when
        Throwable thrown = catchThrowable(() -> new Mail(recipient, "subject", "body"));

        // then
        assertThat(thrown)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("recipient");
    }

    @Test
    void should_refuse_a_message_with_no_subject() {
        // given
        String subject = null;

        // when
        Throwable thrown = catchThrowable(() -> new Mail("a@kora.test", subject, "body"));

        // then
        assertThat(thrown)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("subject");
    }

    @Test
    void should_refuse_an_empty_message() {
        // given
        String body = "";

        // when
        Throwable thrown = catchThrowable(() -> new Mail("a@kora.test", "subject", body));

        // then
        assertThat(thrown)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("body");
    }
}
