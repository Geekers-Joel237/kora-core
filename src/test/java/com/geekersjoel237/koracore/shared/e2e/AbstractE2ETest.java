package com.geekersjoel237.koracore.shared.e2e;

import com.geekersjoel237.koracore.payment.domain.model.Account;
import com.geekersjoel237.koracore.payment.ports.out.repository.AccountRepository;
import com.geekersjoel237.koracore.auth.ports.out.repository.CustomerRepository;
import com.geekersjoel237.koracore.auth.config.SecurityProperties;
import com.geekersjoel237.koracore.auth.domain.vo.OtpCode;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import com.geekersjoel237.koracore.shared.ports.out.store.ExpiringStore;
import com.geekersjoel237.koracore.shared.domain.vo.Id;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.NoOpResponseErrorHandler;
import org.springframework.web.client.RestTemplate;
import com.geekersjoel237.koracore.shared.integration.persistence.KoraPostgres;
import org.testcontainers.containers.PostgreSQLContainer;
import java.util.Date;
import java.nio.charset.StandardCharsets;
import com.geekersjoel237.koracore.auth.domain.model.Customer;
import com.geekersjoel237.koracore.auth.adapters.in.rest.api.login.LoginRequest;
import com.geekersjoel237.koracore.auth.adapters.in.rest.api.refreshToken.RefreshRequest;
import com.geekersjoel237.koracore.auth.adapters.in.rest.api.register.RegisterRequest;
import com.geekersjoel237.koracore.auth.adapters.in.rest.api.shared.OtpResponse;
import com.geekersjoel237.koracore.auth.adapters.in.rest.api.shared.TokensResponse;
import com.geekersjoel237.koracore.auth.adapters.in.rest.api.verifyOtp.VerifyOtpRequest;

/**
 * Base class for all E2E tests.
 * <p>
 * Starts a real HTTP server (RANDOM_PORT) backed by a shared PostgreSQL Testcontainer.
 * Each test gets a clean database via TRUNCATE in @BeforeEach — no @Transactional rollback
 * since requests go through HTTP.
 * <p>
 * Uses RestTemplate with a lenient error handler (never throws on 4xx/5xx) so tests
 * can assert on error status codes without catching exceptions.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@org.springframework.test.context.ActiveProfiles("test")
@org.springframework.context.annotation.Import(TestMailConfig.class)
public abstract class AbstractE2ETest {

    protected static final Id SYSTEM_PROVIDER_ID = new Id("provider-system-001");

    static final PostgreSQLContainer<?> POSTGRES;

    static {
        POSTGRES = KoraPostgres.start();
    }

    @DynamicPropertySource
    static void overridePostgresProperties(DynamicPropertyRegistry registry) {
        KoraPostgres.register(POSTGRES, registry);
    }

    @LocalServerPort
    private int port;

    @Autowired
    protected AccountRepository accountRepository;

    @Autowired
    protected CustomerRepository customerRepository;

    @Autowired
    protected ExpiringStore<OtpCode> otpCodes;

    @Autowired
    private SecurityProperties securityProperties;

    protected RestTemplate http;

    @BeforeEach
    void setupRestTemplateAndTruncate() {
        http = new RestTemplate();
        http.setErrorHandler(new NoOpResponseErrorHandler());

        asOwner().execute(
                "TRUNCATE TABLE refresh_tokens, funds_holds, authorization_records, ledger_entries, trx_state_historics, transactions, accounts, customers, users");
        accountRepository.save(Account.createFloatAccount(Id.generate(), SYSTEM_PROVIDER_ID));
    }

    protected JdbcTemplate asOwner() {
        return KoraPostgres.asOwner(POSTGRES);
    }

    protected String accessTokenFor(String subject, String role) {
        var key = Keys.hmacShaKeyFor(
                securityProperties.jwt().accessSecret().getBytes(StandardCharsets.UTF_8));
        return Jwts.builder()
                .subject(subject)
                .claim("role", role)
                .claim("typ", "access")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 900_000L))
                .signWith(key)
                .compact();
    }

    protected String url(String path) {
        return "http://localhost:" + port + path;
    }

    protected ResponseEntity<OtpResponse> register(String fullName, String email,
                                                    String prefix, String phone, String pin) {
        return http.postForEntity(url("/auth/register"),
                new RegisterRequest(fullName, email, prefix, phone, pin),
                OtpResponse.class);
    }

    protected ResponseEntity<TokensResponse> verifyOtp(String email, String otp) {
        return http.postForEntity(url("/auth/verify-otp"),
                new VerifyOtpRequest(email, otp),
                TokensResponse.class);
    }

    protected ResponseEntity<OtpResponse> login(String email, String pin) {
        return http.postForEntity(url("/auth/login"),
                new LoginRequest(email, pin),
                OtpResponse.class);
    }

    protected ResponseEntity<TokensResponse> refresh(String refreshToken) {
        return http.postForEntity(url("/auth/refresh"),
                new RefreshRequest(refreshToken),
                TokensResponse.class);
    }

    protected TokensResponse registerAndLogin(String email, String fullName,
                                               String prefix, String phone, String pin) {
        register(fullName, email, prefix, phone, pin);
        String otp = waitAndGetOtpCode(email);
        return verifyOtp(email, otp).getBody();
    }

    protected SetupData setupCustomerWithAccount(String email, String fullName,
                                                  String prefix, String phone, String pin) {
        TokensResponse tokens = registerAndLogin(email, fullName, prefix, phone, pin);
        Customer customer = customerRepository.findByEmail(email).orElseThrow();
        Id customerId = customer.snapshot().customerId();
        Id accountId = accountRepository.findByCustomerId(customerId)
                .map(a -> a.snapshot().accountId())
                .orElseGet(() -> {
                    Id newId = Id.generate();
                    accountRepository.save(Account.createCustomerAccount(newId, customerId));
                    return newId;
                });
        return new SetupData(tokens, customerId, accountId);
    }

    protected record SetupData(TokensResponse tokens, Id customerId, Id accountId) {}

    protected String waitAndGetOtpCode(String email) {
        String key = "otp:" + email;
        for (int i = 0; i < 20; i++) { // up to ~1s total
            var otpOpt = otpCodes.get(key);
            if (otpOpt.isPresent()) {
                return otpOpt.get().value();
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException ignored) {
            }
        }
        throw new AssertionError("OTP not found in store for email: " + email);
    }

    protected <T> ResponseEntity<T> postWithToken(String path, Object body,
                                                   String token, Class<T> responseType) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return http.exchange(url(path), HttpMethod.POST,
                new HttpEntity<>(body, headers), responseType);
    }

    protected <T> ResponseEntity<T> getWithToken(String path, String token, Class<T> responseType) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return http.exchange(url(path), HttpMethod.GET,
                new HttpEntity<>(headers), responseType);
    }
}