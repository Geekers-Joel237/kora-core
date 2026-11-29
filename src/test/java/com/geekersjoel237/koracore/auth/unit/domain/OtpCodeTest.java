package com.geekersjoel237.koracore.auth.unit.domain;

import com.geekersjoel237.koracore.auth.domain.vo.OtpCode;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class OtpCodeTest {

    private static final String VALID = "123456";

    @Test
    void should_accept_six_digits() {
        // given
        String digits = VALID;

        // when
        OtpCode code = OtpCode.of(digits);

        // then
        assertThat(code.value()).isEqualTo(VALID);
    }

    @Test
    void should_generate_a_code_its_own_rule_accepts() {
        // given
        int draws = 500;

        // when
        List<OtpCode> generated = IntStream.range(0, draws).mapToObj(i -> OtpCode.generate()).toList();

        // then
        assertThat(generated).allSatisfy(code -> {
            assertThat(code.value()).hasSize(6).containsOnlyDigits();
            assertThat(OtpCode.of(code.value())).isEqualTo(code);
        });
    }

    @Test
    void should_not_always_generate_the_same_code() {
        // given
        int draws = 50;

        // when
        long distinct = IntStream.range(0, draws)
                .mapToObj(i -> OtpCode.generate().value())
                .distinct()
                .count();

        // then
        assertThat(distinct).isGreaterThan(1);
    }

    @Test
    void should_refuse_anything_that_is_not_six_digits() {
        // given
        List<String> invalid = java.util.Arrays.asList(null, "", "   ", "12345", "1234567", "12345a", " 12345");

        // when
        List<Throwable> refusals = invalid.stream()
                .map(value -> catchThrowable(() -> OtpCode.of(value)))
                .toList();

        // then
        assertThat(refusals).allSatisfy(thrown -> assertThat(thrown).isInstanceOf(IllegalArgumentException.class));
    }

    @Test
    void should_compare_by_value() {
        // given
        OtpCode code = OtpCode.of(VALID);

        // when
        OtpCode same = OtpCode.of(VALID);
        OtpCode other = OtpCode.of("000000");

        // then
        assertThat(same).isEqualTo(code);
        assertThat(other).isNotEqualTo(code);
    }

    @Test
    void should_never_print_itself() {
        // given
        OtpCode code = OtpCode.of(VALID);

        // when
        String printed = code.toString();
        String interpolated = "code=" + code;

        // then
        assertThat(printed).isEqualTo("***").doesNotContain(VALID);
        assertThat(interpolated).doesNotContain(VALID);
    }
}
