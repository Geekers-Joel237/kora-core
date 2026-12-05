package com.geekersjoel237.koracore.auth.unit.config;

import com.geekersjoel237.koracore.auth.config.SecurityProperties;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class SecurityPropertiesTest {

    private static final Validator VALIDATOR =
            Validation.buildDefaultValidatorFactory().getValidator();

    private static final String ACCESS = "test-access-key-must-be-at-least-32-chars!!";
    private static final String REFRESH = "test-refresh-key-must-be-at-least-32-chars!";

    private static SecurityProperties.Jwt jwt(String access, String refresh) {
        return new SecurityProperties.Jwt(access, refresh, 15, 7);
    }

    @Test
    void should_accept_two_distinct_keys() {
        // given
        SecurityProperties.Jwt jwt = jwt(ACCESS, REFRESH);

        // when
        Set<ConstraintViolation<SecurityProperties.Jwt>> violations = VALIDATOR.validate(jwt);

        // then
        assertThat(violations).isEmpty();
    }

    @Test
    void should_refuse_the_same_key_for_both_uses() {
        // given
        SecurityProperties.Jwt jwt = jwt(ACCESS, ACCESS);

        // when
        Set<ConstraintViolation<SecurityProperties.Jwt>> violations = VALIDATOR.validate(jwt);

        // then
        assertThat(violations)
                .extracting(ConstraintViolation::getMessage)
                .containsExactly("access-secret and refresh-secret must differ");
    }

    @Test
    void should_refuse_a_short_refresh_key() {
        // given
        SecurityProperties.Jwt jwt = jwt(ACCESS, "too-short");

        // when
        Set<ConstraintViolation<SecurityProperties.Jwt>> violations = VALIDATOR.validate(jwt);

        // then
        assertThat(violations)
                .extracting(v -> v.getPropertyPath().toString())
                .containsExactly("refreshSecret");
    }

    @Test
    void should_refuse_a_missing_access_key() {
        // given
        SecurityProperties.Jwt jwt = jwt(null, REFRESH);

        // when
        Set<ConstraintViolation<SecurityProperties.Jwt>> violations = VALIDATOR.validate(jwt);

        // then
        assertThat(violations)
                .extracting(v -> v.getPropertyPath().toString())
                .containsExactly("accessSecret");
    }
}
