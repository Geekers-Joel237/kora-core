package com.geekersjoel237.koracore.auth.integration.security;

import com.geekersjoel237.koracore.auth.adapters.out.persistence.JpaUserRepository;
import com.geekersjoel237.koracore.auth.adapters.out.security.JwtTokenIssuer;
import com.geekersjoel237.koracore.auth.config.SecurityProperties;
import com.geekersjoel237.koracore.auth.domain.enums.Role;
import com.geekersjoel237.koracore.auth.domain.exception.InvalidTokenException;
import com.geekersjoel237.koracore.auth.domain.model.User;
import com.geekersjoel237.koracore.auth.domain.vo.RefreshToken;
import com.geekersjoel237.koracore.auth.domain.vo.Tokens;
import com.geekersjoel237.koracore.shared.domain.vo.Id;
import com.geekersjoel237.koracore.shared.integration.persistence.AbstractRepositoryTest;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;

import static java.time.temporal.ChronoUnit.DAYS;
import static java.time.temporal.ChronoUnit.HOURS;
import static java.time.temporal.ChronoUnit.MINUTES;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class JwtTokenIssuerTest extends AbstractRepositoryTest {

    @Autowired
    private JwtTokenIssuer issuer;

    @Autowired
    private SecurityProperties security;

    @Autowired
    private JpaUserRepository users;

    @PersistenceContext
    private EntityManager em;

    private Id userId;
    private User user;

    @BeforeEach
    void aUserExists() {
        userId = Id.generate();
        user = User.create(userId, "Grace Hopper", userId.value() + "@example.com", Role.CUSTOMER);
        users.save(user);
        em.flush();
    }

    private String signed(String secret, String use, String role, String jti) {
        var builder = Jwts.builder()
                .subject(userId.value())
                .expiration(Date.from(Instant.now().plus(1, DAYS)));
        if (use != null)
            builder.claim("typ", use);
        if (role != null)
            builder.claim("role", role);
        if (jti != null)
            builder.id(jti);
        return builder.signWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8)))
                .compact();
    }


    @Test
    void should_issue_an_access_token_living_fifteen_minutes() {
        // given
        Instant before = Instant.now();

        // when
        Tokens tokens = issuer.issue(user);

        // then
        assertThat(tokens.accessToken().expiresAt())
                .isAfter(before.plus(14, MINUTES))
                .isBefore(Instant.now().plus(16, MINUTES));
    }

    @Test
    void should_issue_a_refresh_token_living_seven_days() {
        // given
        Instant before = Instant.now();

        // when
        Tokens tokens = issuer.issue(user);

        // then
        assertThat(tokens.refreshToken().expiresAt())
                .isAfter(before.plus(6, DAYS).plus(23, HOURS))
                .isBefore(Instant.now().plus(7, DAYS).plus(1, HOURS));
    }

    @Test
    void should_issue_distinct_tokens_on_successive_calls() {
        // given
        Tokens t1 = issuer.issue(user);

        // when
        Tokens t2 = issuer.issue(user);

        // then
        assertThat(t1.accessToken().token()).isNotEqualTo(t2.accessToken().token());
        assertThat(t1.refreshToken().token()).isNotEqualTo(t2.refreshToken().token());
    }

    @Test
    void should_name_the_holder_of_a_refresh_token() {
        // given
        Tokens tokens = issuer.issue(user);

        // when
        Id holder = issuer.holderOf(tokens.refreshToken().token());

        // then
        assertThat(holder).isEqualTo(userId);
    }

    @Test
    void should_refuse_an_access_token_presented_for_refresh() {
        // given
        Tokens tokens = issuer.issue(user);
        RefreshToken misused = RefreshToken.of(tokens.accessToken().token().value());

        // when
        Throwable thrown = catchThrowable(() -> issuer.holderOf(misused));

        // then
        assertThat(thrown).isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void should_refuse_a_refresh_claim_signed_with_the_access_key() {
        // given
        String forged = signed(security.jwt().accessSecret(), "refresh", null, Id.generate().value());

        // when
        Throwable thrown = catchThrowable(() -> issuer.holderOf(RefreshToken.of(forged)));

        // then
        assertThat(thrown)
                .isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void should_refuse_an_access_claim_signed_with_the_refresh_key() {
        // given
        String confused = signed(security.jwt().refreshSecret(), "access", null, Id.generate().value());

        // when
        Throwable thrown = catchThrowable(() -> issuer.holderOf(RefreshToken.of(confused)));

        // then
        assertThat(thrown)
                .isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void should_refuse_a_signed_token_without_use_claim() {
        // given
        String legacy = signed(security.jwt().refreshSecret(), null, null, Id.generate().value());

        // when
        Throwable thrown = catchThrowable(() -> issuer.holderOf(RefreshToken.of(legacy)));

        // then
        assertThat(thrown)
                .isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void should_refuse_a_token_signed_with_another_key() {
        // given
        String forged = signed("another-secret-key-also-at-least-32-chars", "refresh", null,
                Id.generate().value());

        // when
        Throwable thrown = catchThrowable(() -> issuer.holderOf(RefreshToken.of(forged)));

        // then
        assertThat(thrown)
                .isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void should_refuse_a_well_signed_refresh_token_it_never_issued() {
        // given
        String unknown = signed(security.jwt().refreshSecret(), "refresh", null, Id.generate().value());

        // when
        Throwable thrown = catchThrowable(() -> issuer.holderOf(RefreshToken.of(unknown)));

        // then
        assertThat(thrown)
                .describedAs("a genuine signature is not enough: the issuer must remember the token")
                .isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void should_refuse_a_refresh_token_without_id() {
        // given
        String anonymous = signed(security.jwt().refreshSecret(), "refresh", null, null);

        // when
        Throwable thrown = catchThrowable(() -> issuer.holderOf(RefreshToken.of(anonymous)));

        // then
        assertThat(thrown)
                .isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void should_refuse_a_refresh_token_once_revoked() {
        // given
        Tokens tokens = issuer.issue(user);
        issuer.revoke(tokens.refreshToken().token());

        // when
        Throwable thrown = catchThrowable(() -> issuer.holderOf(tokens.refreshToken().token()));

        // then
        assertThat(thrown)
                .isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void should_accept_revoking_the_same_refresh_token_twice() {
        // given
        Tokens tokens = issuer.issue(user);
        issuer.revoke(tokens.refreshToken().token());

        // when
        Throwable thrown = catchThrowable(() -> issuer.revoke(tokens.refreshToken().token()));

        // then
        assertThat(thrown).isNull();
    }

    @Test
    void should_end_only_the_session_of_the_revoked_token() {
        // given
        Tokens phone = issuer.issue(user);
        Tokens tablet = issuer.issue(user);

        // when
        issuer.revoke(phone.refreshToken().token());

        // then
        assertThat(issuer.holderOf(tablet.refreshToken().token())).isEqualTo(userId);
    }

    @Test
    void should_refuse_to_revoke_an_access_token() {
        // given
        Tokens tokens = issuer.issue(user);
        RefreshToken misused = RefreshToken.of(tokens.accessToken().token().value());

        // when
        Throwable thrown = catchThrowable(() -> issuer.revoke(misused));

        // then
        assertThat(thrown).isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void should_refuse_to_revoke_a_token_signed_with_another_key() {
        // given
        String forged = signed("another-secret-key-also-at-least-32-chars", "refresh", null,
                Id.generate().value());

        // when
        Throwable thrown = catchThrowable(() -> issuer.revoke(RefreshToken.of(forged)));

        // then
        assertThat(thrown)
                .isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void should_exchange_a_refresh_token_for_a_new_pair() {
        // given
        Tokens tokens = issuer.issue(user);

        // when
        Tokens renewed = issuer.renew(tokens.refreshToken().token(), user);

        // then
        assertThat(renewed.refreshToken().token()).isNotEqualTo(tokens.refreshToken().token());
        assertThat(issuer.holderOf(renewed.refreshToken().token())).isEqualTo(userId);
    }

    @Test
    void should_refuse_to_exchange_a_refresh_token_twice() {
        // given
        Tokens tokens = issuer.issue(user);
        issuer.renew(tokens.refreshToken().token(), user);

        // when
        Throwable thrown = catchThrowable(() -> issuer.renew(tokens.refreshToken().token(), user));

        // then
        assertThat(thrown)
                .describedAs("the family revocation commits in its own transaction; AuthE2ETest observes it")
                .isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void should_end_the_renewed_tokens_too_when_logging_out_with_an_older_one() {
        // given
        Tokens tokens = issuer.issue(user);
        Tokens renewed = issuer.renew(tokens.refreshToken().token(), user);

        // when
        issuer.revoke(tokens.refreshToken().token());
        Throwable thrown = catchThrowable(() -> issuer.holderOf(renewed.refreshToken().token()));

        // then
        assertThat(thrown)
                .isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void should_refuse_to_exchange_a_revoked_refresh_token() {
        // given
        Tokens tokens = issuer.issue(user);
        issuer.revoke(tokens.refreshToken().token());

        // when
        Throwable thrown = catchThrowable(() -> issuer.renew(tokens.refreshToken().token(), user));

        // then
        assertThat(thrown)
                .isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void should_refuse_to_exchange_an_access_token() {
        // given
        Tokens tokens = issuer.issue(user);
        RefreshToken misused = RefreshToken.of(tokens.accessToken().token().value());

        // when
        Throwable thrown = catchThrowable(() -> issuer.renew(misused, user));

        // then
        assertThat(thrown).isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void should_authenticate_the_bearer_of_an_access_token() {
        // given
        Tokens tokens = issuer.issue(user);

        // when
        var bearer = issuer.authenticate(tokens.accessToken().token().value());

        // then
        assertThat(bearer)
                .contains(new JwtTokenIssuer.Bearer(userId, Role.CUSTOMER));
    }

    @Test
    void should_not_authenticate_with_a_refresh_token() {
        // given
        Tokens tokens = issuer.issue(user);

        // when
        var bearer = issuer.authenticate(tokens.refreshToken().token().value());

        // then
        assertThat(bearer).isEmpty();
    }

    @Test
    void should_not_authenticate_a_refresh_claim_even_under_the_access_key() {
        // given
        String confused = signed(security.jwt().accessSecret(), "refresh", "CUSTOMER", null);

        // when
        var bearer = issuer.authenticate(confused);

        // then
        assertThat(bearer).isEmpty();
    }

    @Test
    void should_not_authenticate_an_unknown_or_missing_role() {
        // given
        String unknownRole = signed(security.jwt().accessSecret(), "access", "ROOT", null);
        String noRole = signed(security.jwt().accessSecret(), "access", null, null);

        // when
        var withUnknownRole = issuer.authenticate(unknownRole);
        var withoutRole = issuer.authenticate(noRole);

        // then
        assertThat(withUnknownRole).isEmpty();
        assertThat(withoutRole).isEmpty();
    }

    @Test
    void should_not_authenticate_garbage() {
        // given
        String garbage = "not-a-jwt";

        // when
        var bearer = issuer.authenticate(garbage);

        // then
        assertThat(bearer).isEmpty();
    }
}
