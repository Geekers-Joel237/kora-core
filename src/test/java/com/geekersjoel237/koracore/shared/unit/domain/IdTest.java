package com.geekersjoel237.koracore.shared.unit.domain;

import com.geekersjoel237.koracore.shared.domain.vo.Id;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class IdTest {

    @Test
    void should_create_id_when_value_is_provided() {
        // given
        String value = "001";

        // when
        Id id = new Id(value);

        // then
        assertThat(id.value()).isEqualTo(value);
    }

    @Test
    void should_create_id_when_value_is_uuid_format() {
        // given
        String value = "abc-123";

        // when
        Id id = new Id(value);

        // then
        assertThat(id.value()).isEqualTo(value);
    }

    @Test
    void should_generate_valid_uuid_when_generate_called() {
        // given

        // when
        Id generated = Id.generate();

        // then
        assertThat(generated).isNotNull();
        assertThat(generated.value()).isNotBlank();
    }

    @Test
    void should_generate_different_ids_on_each_call() {
        // given
        Id first = Id.generate();

        // when
        Id second = Id.generate();

        // then
        assertThat(second.value()).isNotEqualTo(first.value());
    }

    @Test
    void should_throw_when_value_is_null() {
        // given
        String value = null;

        // when
        Throwable thrown = catchThrowable(() -> new Id(value));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_throw_when_value_is_empty() {
        // given
        String value = "";

        // when
        Throwable thrown = catchThrowable(() -> new Id(value));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_throw_when_value_is_blank() {
        // given
        String value = "   ";

        // when
        Throwable thrown = catchThrowable(() -> new Id(value));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_be_equal_when_same_value() {
        // given
        Id first = new Id("001");

        // when
        Id second = new Id("001");

        // then
        assertThat(second).isEqualTo(first);
    }

    @Test
    void should_not_be_equal_when_different_value() {
        // given
        Id first = new Id("001");

        // when
        Id second = new Id("002");

        // then
        assertThat(second).isNotEqualTo(first);
    }

    @Test
    void should_always_return_same_value() {
        // given
        Id id = new Id("001");

        // when
        String value = id.value();

        // then
        assertThat(id.value()).isEqualTo(value);
    }
}
