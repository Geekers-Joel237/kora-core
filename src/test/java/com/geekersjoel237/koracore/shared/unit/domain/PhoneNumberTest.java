package com.geekersjoel237.koracore.shared.unit.domain;

import com.geekersjoel237.koracore.shared.domain.vo.PhoneNumber;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class PhoneNumberTest {

    private static final String NUMBER = "0700000000";

    @Test
    void should_create_phone_number_when_valid_prefix_and_number() {
        // given
        String prefix = "+225";

        // when
        PhoneNumber phone = PhoneNumber.of(prefix, NUMBER);

        // then
        assertThat(phone.prefix()).isEqualTo(prefix);
        assertThat(phone.number()).isEqualTo(NUMBER);
    }

    @Test
    void should_return_full_number_when_concatenating_prefix_and_number() {
        // given
        PhoneNumber phone = PhoneNumber.of("+225", NUMBER);

        // when
        String full = phone.fullNumber();

        // then
        assertThat(full).isEqualTo("+2250700000000");
    }

    @Test
    void should_return_correct_prefix() {
        // given
        PhoneNumber phone = PhoneNumber.of("+225", NUMBER);

        // when
        String prefix = phone.prefix();

        // then
        assertThat(prefix).isEqualTo("+225");
    }

    @Test
    void should_return_correct_number() {
        // given
        PhoneNumber phone = PhoneNumber.of("+225", NUMBER);

        // when
        String number = phone.number();

        // then
        assertThat(number).isEqualTo(NUMBER);
    }

    @Test
    void should_throw_when_prefix_is_null() {
        // given
        String prefix = null;

        // when
        Throwable thrown = catchThrowable(() -> PhoneNumber.of(prefix, NUMBER));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_throw_when_prefix_is_blank() {
        // given
        String prefix = "";

        // when
        Throwable thrown = catchThrowable(() -> PhoneNumber.of(prefix, NUMBER));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_throw_when_prefix_does_not_start_with_plus() {
        // given
        String prefix = "225";

        // when
        Throwable thrown = catchThrowable(() -> PhoneNumber.of(prefix, NUMBER));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_throw_when_prefix_contains_letters() {
        // given
        String prefix = "+abc";

        // when
        Throwable thrown = catchThrowable(() -> PhoneNumber.of(prefix, NUMBER));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_throw_when_prefix_too_long() {
        // given
        String prefix = "+12345";

        // when
        Throwable thrown = catchThrowable(() -> PhoneNumber.of(prefix, NUMBER));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_throw_when_prefix_is_only_plus() {
        // given
        String prefix = "+";

        // when
        Throwable thrown = catchThrowable(() -> PhoneNumber.of(prefix, NUMBER));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_throw_when_number_is_null() {
        // given
        String number = null;

        // when
        Throwable thrown = catchThrowable(() -> PhoneNumber.of("+225", number));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_throw_when_number_is_blank() {
        // given
        String number = "";

        // when
        Throwable thrown = catchThrowable(() -> PhoneNumber.of("+225", number));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_throw_when_number_contains_letters() {
        // given
        String number = "ABCDEFGHIJ";

        // when
        Throwable thrown = catchThrowable(() -> PhoneNumber.of("+225", number));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_throw_when_number_too_short() {
        // given
        String number = "070000";

        // when
        Throwable thrown = catchThrowable(() -> PhoneNumber.of("+225", number));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_throw_when_number_too_long() {
        // given
        String number = "0700000000000000";

        // when
        Throwable thrown = catchThrowable(() -> PhoneNumber.of("+225", number));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_be_equal_when_same_prefix_and_number() {
        // given
        PhoneNumber first = PhoneNumber.of("+225", NUMBER);

        // when
        PhoneNumber second = PhoneNumber.of("+225", NUMBER);

        // then
        assertThat(second).isEqualTo(first);
    }

    @Test
    void should_not_be_equal_when_different_number() {
        // given
        PhoneNumber first = PhoneNumber.of("+225", NUMBER);

        // when
        PhoneNumber other = PhoneNumber.of("+225", "0701010101");

        // then
        assertThat(other).isNotEqualTo(first);
    }

    @Test
    void should_always_return_same_full_number() {
        // given
        PhoneNumber phone = PhoneNumber.of("+225", NUMBER);

        // when
        String full = phone.fullNumber();

        // then
        assertThat(phone.fullNumber()).isEqualTo(full);
    }

    @Test
    void should_never_reveal_itself_when_printed() {
        // given
        PhoneNumber phone = PhoneNumber.of("+237", "600000123");

        // when
        String printed = phone.toString();

        // then
        assertThat(printed).doesNotContain("600000123");
        assertThat(phone.fullNumber())
                .describedAs("the value is still available to whoever asks for it explicitly")
                .isEqualTo("+237600000123");
    }

    @Test
    void should_mask_the_middle_and_keep_the_ends() {
        // given
        PhoneNumber phone = PhoneNumber.of("+237", "600000123");

        // when
        String masked = phone.masked();

        // then
        assertThat(masked).isEqualTo("+237600***123");
    }

    @Test
    void should_never_reveal_itself_through_the_record_that_holds_it() {
        // given
        record Envelope(String customerId, PhoneNumber recipient) {
        }
        Envelope envelope = new Envelope("cust-1", PhoneNumber.of("+237", "600000123"));

        // when
        String printed = envelope.toString();

        // then
        assertThat(printed)
                .describedAs("a command's generated toString() prints its components")
                .doesNotContain("600000123");
    }
}
