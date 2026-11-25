package com.geekersjoel237.koracore.shared.unit.domain;

import com.geekersjoel237.koracore.shared.domain.vo.Pin;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class PinTest {

    private static final String SECRET = "483920";

    @Test
    void should_never_reveal_its_value_when_printed() {
        // given
        Pin pin = Pin.of(SECRET);

        // when
        String printed = pin.toString();

        // then
        assertThat(printed).doesNotContain(SECRET);
    }

    @Test
    void should_never_reveal_its_value_through_string_interpolation() {
        // given
        Pin pin = Pin.of(SECRET);

        // when
        String interpolated = "pin=" + pin;

        // then
        assertThat(interpolated)
                .describedAs("concatenation calls toString(), which is how PINs reach logs")
                .doesNotContain(SECRET);
    }

    @Test
    void should_never_reveal_its_value_through_the_record_that_holds_it() {
        // given
        record Envelope(String customerId, Pin pin) {
        }
        Envelope envelope = new Envelope("cust-1", Pin.of(SECRET));

        // when
        String printed = envelope.toString();

        // then
        assertThat(printed)
                .describedAs("a command's generated toString() prints its components")
                .doesNotContain(SECRET);
    }

    @Test
    void should_still_compare_on_the_real_value() {
        // given
        Pin pin = Pin.of(SECRET);

        // when
        Pin same = Pin.of(SECRET);
        Pin other = Pin.of("000000");

        // then
        assertThat(same)
                .describedAs("a redacted toString() must not make every PIN equal")
                .isEqualTo(pin);
        assertThat(other).isNotEqualTo(pin);
    }

    @Test
    void should_hand_the_value_over_when_asked() {
        // given
        Pin pin = Pin.of(SECRET);

        // when
        String value = pin.value();

        // then
        assertThat(value).isEqualTo(SECRET);
    }

    @Test
    void should_refuse_to_exist_without_a_value() {
        // given
        String blank = "  ";

        // when
        Throwable fromBlank = catchThrowable(() -> Pin.of(blank));
        Throwable fromNull = catchThrowable(() -> Pin.of(null));

        // then
        assertThat(fromBlank).isInstanceOf(IllegalArgumentException.class);
        assertThat(fromNull).isInstanceOf(IllegalArgumentException.class);
    }
}
