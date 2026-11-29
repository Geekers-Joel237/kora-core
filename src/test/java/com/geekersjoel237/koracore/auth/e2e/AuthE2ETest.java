package com.geekersjoel237.koracore.auth.e2e;

import com.geekersjoel237.koracore.shared.e2e.AbstractE2ETest;
import com.geekersjoel237.koracore.auth.adapters.in.rest.api.logout.LogoutRequest;
import com.geekersjoel237.koracore.auth.adapters.in.rest.api.shared.OtpResponse;
import com.geekersjoel237.koracore.auth.adapters.in.rest.api.shared.TokensResponse;
import com.geekersjoel237.koracore.auth.adapters.in.rest.api.register.RegisterRequest;
import com.geekersjoel237.koracore.auth.adapters.in.rest.api.verifyOtp.VerifyOtpRequest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

class AuthE2ETest extends AbstractE2ETest {

    private static final String EMAIL    = "alice@example.com";
    private static final String FULL_NAME = "Alice";
    private static final String PREFIX   = "+225";
    private static final String PHONE    = "07000001001";
    private static final String PIN      = "1234";

    @Test
    void should_register_successfully_and_return_otp() {
        // given
        String email = EMAIL;

        // when
        ResponseEntity<OtpResponse> response = register(FULL_NAME, email, PREFIX, PHONE, PIN);

        // then
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().message()).containsIgnoringCase("otp");
    }

    @Test
    void should_return_409_when_email_already_registered() {
        // given
        register(FULL_NAME, EMAIL, PREFIX, PHONE, PIN);

        // when
        ResponseEntity<String> duplicate = http.postForEntity(url("/auth/register"),
                new RegisterRequest(
                        FULL_NAME, EMAIL, "+237", "677000001", PIN),
                String.class);

        // then
        assertThat(duplicate.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void should_verify_otp_and_return_access_and_refresh_tokens() {
        // given
        register(FULL_NAME, EMAIL, PREFIX, PHONE, PIN);
        String otp = waitAndGetOtpCode(EMAIL);

        // when
        ResponseEntity<TokensResponse> response = verifyOtp(EMAIL, otp);

        // then
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        TokensResponse tokens = response.getBody();
        assertThat(tokens).isNotNull();
        assertThat(tokens.accessToken()).isNotBlank();
        assertThat(tokens.refreshToken()).isNotBlank();
        assertThat(tokens.accessTokenExpiry()).isNotNull();
        assertThat(tokens.refreshTokenExpiry()).isNotNull();
    }

    @Test
    void should_return_401_for_invalid_otp_code() {
        // given
        register(FULL_NAME, EMAIL, PREFIX, PHONE, PIN);

        // when
        ResponseEntity<TokensResponse> response = verifyOtp(EMAIL, "000000");

        // then
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void should_return_401_for_otp_with_unknown_email() {
        // given
        String unknown = "unknown@example.com";

        // when
        ResponseEntity<TokensResponse> response = verifyOtp(unknown, "123456");

        // then
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void should_login_with_valid_pin_and_return_otp() {
        // given
        register(FULL_NAME, EMAIL, PREFIX, PHONE, PIN);
        String otp = waitAndGetOtpCode(EMAIL);
        verifyOtp(EMAIL, otp);

        // when
        ResponseEntity<OtpResponse> loginResp = login(EMAIL, PIN);

        // then
        assertThat(loginResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        Assertions.assertNotNull(loginResp.getBody());
        assertThat(loginResp.getBody().message()).containsIgnoringCase("otp");
    }

    @Test
    void should_return_401_for_wrong_pin_on_login() {
        // given
        register(FULL_NAME, EMAIL, PREFIX, PHONE, PIN);
        String otp = waitAndGetOtpCode(EMAIL);
        verifyOtp(EMAIL, otp);

        // when
        ResponseEntity<OtpResponse> response = login(EMAIL, "0000");

        // then
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void should_refresh_token_successfully() {
        // given
        TokensResponse tokens = registerAndLogin(EMAIL, FULL_NAME, PREFIX, PHONE, PIN);

        // when
        ResponseEntity<TokensResponse> response = refresh(tokens.refreshToken());

        // then
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        TokensResponse newTokens = response.getBody();
        Assertions.assertNotNull(newTokens);
        assertThat(newTokens.accessToken()).isNotBlank();
        assertThat(newTokens.refreshToken()).isNotBlank();
    }

    @Test
    void should_reject_access_token_on_refresh() {
        // given
        TokensResponse tokens = registerAndLogin(EMAIL, FULL_NAME, PREFIX, PHONE, PIN);

        // when
        ResponseEntity<TokensResponse> response = refresh(tokens.accessToken());

        // then
        assertThat(response.getStatusCode())
                .describedAs("L-10: a stolen 15-minute access token must not buy a 7-day refresh token")
                .isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void should_reject_refresh_token_as_bearer() {
        // given
        SetupData ctx = setupCustomerWithAccount(EMAIL, FULL_NAME, PREFIX, PHONE, PIN);

        // when
        ResponseEntity<String> response = getWithToken(
                "/payments/balance", ctx.tokens().refreshToken(), String.class);

        // then
        assertThat(response.getStatusCode())
                .describedAs("L-10: 401, not a 403 that would mean a missing role claim saved the route")
                .isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    private ResponseEntity<String> logout(String refreshToken) {
        return http.postForEntity(url("/auth/logout"), new LogoutRequest(refreshToken), String.class);
    }

    @Test
    void should_refuse_a_refresh_token_after_logout() {
        // given
        TokensResponse tokens = registerAndLogin(EMAIL, FULL_NAME, PREFIX, PHONE, PIN);

        // when
        ResponseEntity<String> loggedOut = logout(tokens.refreshToken());

        // then
        assertThat(loggedOut.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(refresh(tokens.refreshToken()).getStatusCode())
                .describedAs("L-10: logging out ends the refresh token on the server, not only on the client")
                .isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void should_end_the_session_when_a_spent_refresh_token_is_replayed() {
        // given
        TokensResponse tokens = registerAndLogin(EMAIL, FULL_NAME, PREFIX, PHONE, PIN);
        TokensResponse renewed = refresh(tokens.refreshToken()).getBody();
        Assertions.assertNotNull(renewed);

        // when
        ResponseEntity<TokensResponse> replay = refresh(tokens.refreshToken());

        // then
        assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(refresh(renewed.refreshToken()).getStatusCode())
                .describedAs("L-10: a replay means two parties hold the token, so the whole session ends")
                .isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void should_accept_logging_out_twice() {
        // given
        TokensResponse tokens = registerAndLogin(EMAIL, FULL_NAME, PREFIX, PHONE, PIN);
        logout(tokens.refreshToken());

        // when
        var second = logout(tokens.refreshToken());

        // then
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
    }

    @Test
    void should_refuse_to_log_out_with_an_access_token() {
        // given
        TokensResponse tokens = registerAndLogin(EMAIL, FULL_NAME, PREFIX, PHONE, PIN);

        // when
        var response = logout(tokens.accessToken());

        // then
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void should_return_400_when_email_is_invalid() {
        // given
        RegisterRequest request = new RegisterRequest("Joel", "not-an-email", "+225", "07000001001", "1234");

        // when
        ResponseEntity<String> response = http.postForEntity(url("/auth/register"), request, String.class);

        // then
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("email");
    }

    @Test
    void should_return_400_when_otp_code_is_not_six_digits() {
        // given
        VerifyOtpRequest request = new VerifyOtpRequest("valid@example.com", "12");

        // when
        ResponseEntity<String> response = http.postForEntity(url("/auth/verify-otp"), request, String.class);

        // then
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("code");
    }

    @Test
    void should_return_400_when_from_date_is_invalid_format() {
        // given
        SetupData ctx = setupCustomerWithAccount(
                "hist@example.com", "Hist", "+225", "07000009999", "1234");

        // when
        ResponseEntity<String> response = getWithToken(
                "/payments/history?from=not-a-date",
                ctx.tokens().accessToken(), String.class);

        // then
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("from");
    }
}