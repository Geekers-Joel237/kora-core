package com.geekersjoel237.koracore.auth.unit.application;

import com.geekersjoel237.koracore.auth.domain.enums.OtpPurpose;
import com.geekersjoel237.koracore.shared.ports.out.mail.Mail;
import com.geekersjoel237.koracore.auth.ports.out.otp.OtpChallenge;
import com.geekersjoel237.koracore.auth.adapters.out.otp.MailedOtpChallenge;
import com.geekersjoel237.koracore.auth.domain.enums.Role;
import com.geekersjoel237.koracore.auth.domain.exception.CustomerNotFoundException;
import com.geekersjoel237.koracore.auth.domain.exception.InvalidOtpException;
import com.geekersjoel237.koracore.auth.domain.exception.OtpExpiredException;
import com.geekersjoel237.koracore.auth.domain.exception.PinValidationException;
import com.geekersjoel237.koracore.auth.domain.model.Customer;
import com.geekersjoel237.koracore.auth.domain.model.User;
import com.geekersjoel237.koracore.auth.ports.out.security.CustomerPinEncoder;
import com.geekersjoel237.koracore.shared.domain.vo.Id;
import com.geekersjoel237.koracore.shared.domain.vo.PhoneNumber;
import com.geekersjoel237.koracore.auth.adapters.out.security.BCryptCustomerPinEncoder;
import com.geekersjoel237.koracore.payment.unit.doubles.InMemoryAccountRepository;
import com.geekersjoel237.koracore.auth.unit.doubles.InMemoryCustomerRepository;
import com.geekersjoel237.koracore.shared.unit.doubles.InMemoryMailPort;
import com.geekersjoel237.koracore.shared.adapters.out.store.InMemoryExpiringStore;
import com.geekersjoel237.koracore.shared.unit.doubles.MutableClock;
import com.geekersjoel237.koracore.shared.ports.out.store.ExpiringStore;
import com.geekersjoel237.koracore.auth.unit.doubles.InMemoryUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import com.geekersjoel237.koracore.shared.domain.vo.Pin;
import com.geekersjoel237.koracore.auth.adapters.out.security.CustomerPinVerifier;
import com.geekersjoel237.koracore.auth.domain.vo.OtpCode;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class AuthServiceTest {

    private static final Id USER_ID = new Id("user-001");
    private static final Id CUST_ID = new Id("user-001");
    private static final String EMAIL = "test@koracore.com";
    private static final Pin RAW_PIN = Pin.of("123456");

    private static final Duration OTP_VALIDITY = Duration.ofMinutes(5);

    private final CustomerPinEncoder pinEncoder = new BCryptCustomerPinEncoder();
    private InMemoryUserRepository userRepo;
    private InMemoryCustomerRepository customerRepo;
    private InMemoryAccountRepository accountRepo;
    private MutableClock clock;
    private ExpiringStore<OtpCode> otpCodes;
    private InMemoryMailPort mailPort;
    private OtpChallenge otpChallenge;
    private CustomerPinVerifier pinVerifier;

    @BeforeEach
    void setUp() {
        userRepo = new InMemoryUserRepository();
        customerRepo = new InMemoryCustomerRepository();
        accountRepo = new InMemoryAccountRepository();
        clock = MutableClock.at(Instant.now());
        otpCodes = new InMemoryExpiringStore<>(clock);
        mailPort = new InMemoryMailPort();
        pinVerifier = new CustomerPinVerifier(customerRepo, pinEncoder);
        otpChallenge = new MailedOtpChallenge(otpCodes, mailPort, OTP_VALIDITY);
    }

    private static final OtpPurpose PURPOSE = OtpPurpose.LOGIN;
    private static final Pattern SIX_DIGITS = Pattern.compile("\\b(\\d{6})\\b");

    private String issueAndReadCode() {
        otpChallenge.issue(EMAIL, PURPOSE);
        return codeInTheMailTo(EMAIL);
    }

    private String codeInTheMailTo(String email) {
        Mail mail = mailPort.lastMailTo(email).orElseThrow(
                () -> new AssertionError("No mail was sent to " + email));
        Matcher matcher = SIX_DIGITS.matcher(mail.body());
        if (!matcher.find())
            throw new AssertionError("No six-digit code in the mail body: " + mail.body());
        return matcher.group(1);
    }

    private Customer buildCustomerWithPin(Pin pin) {
        User user = User.create(USER_ID, "Joel Geekers", EMAIL, Role.CUSTOMER);
        PhoneNumber phone = PhoneNumber.of("+237", "699887766");
        return Customer.create(user, phone, pin, pinEncoder);
    }

    @Test
    void should_not_throw_when_pin_is_correct() {
        // given
        customerRepo.save(buildCustomerWithPin(RAW_PIN));

        // when
        Throwable thrown = catchThrowable(() -> pinVerifier.verify(CUST_ID, RAW_PIN));

        // then
        assertThat(thrown).isNull();
    }

    @Test
    void should_throw_pin_validation_exception_when_pin_is_wrong() {
        // given
        customerRepo.save(buildCustomerWithPin(RAW_PIN));

        // when
        Throwable thrown = catchThrowable(() -> pinVerifier.verify(CUST_ID, Pin.of("wrong!")));

        // then
        assertThat(thrown).isInstanceOf(PinValidationException.class);
    }

    @Test
    void should_throw_illegal_argument_exception_when_pin_is_null() {
        // given
        Pin noPin = null;

        // when
        Throwable thrown = catchThrowable(() -> pinVerifier.verify(CUST_ID, noPin));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_throw_customer_not_found_exception_when_customer_is_unknown() {
        // given
        Id ghost = new Id("ghost");

        // when
        Throwable thrown = catchThrowable(() -> pinVerifier.verify(ghost, RAW_PIN));

        // then
        assertThat(thrown).isInstanceOf(CustomerNotFoundException.class);
    }

    @Test
    void should_generate_six_digit_numeric_otp() {
        // given
        String email = EMAIL;

        // when
        otpChallenge.issue(email, PURPOSE);

        // then
        assertThat(codeInTheMailTo(email)).matches("\\d{6}");
    }

    @Test
    void should_generate_different_codes_on_successive_calls() {
        // given
        Set<String> codes = new HashSet<>();

        // when
        for (int i = 0; i < 10; i++)
            codes.add(issueAndReadCode());

        // then
        assertThat(codes).hasSizeGreaterThan(1);
    }

    @Test
    void should_not_throw_and_delete_otp_after_successful_verify() {
        // given
        String code = issueAndReadCode();

        // when
        Throwable thrown = catchThrowable(() -> otpChallenge.consume(EMAIL, OtpCode.of(code)));

        // then
        assertThat(thrown).isNull();
        assertThat(otpCodes.get("otp:" + EMAIL)).isEmpty();
    }

    @Test
    void should_throw_invalid_otp_exception_when_code_is_wrong() {
        // given
        otpChallenge.issue(EMAIL, PURPOSE);

        // when
        Throwable thrown = catchThrowable(() -> otpChallenge.consume(EMAIL, OtpCode.of("000000")));

        // then
        assertThat(thrown).isInstanceOf(InvalidOtpException.class);
    }

    @Test
    void should_throw_otp_expired_exception_when_key_is_absent() {
        // given
        OtpCode neverIssued = OtpCode.of("123456");

        // when
        Throwable thrown = catchThrowable(() -> otpChallenge.consume(EMAIL, neverIssued));

        // then
        assertThat(thrown).isInstanceOf(OtpExpiredException.class);
    }

    @Test
    void should_throw_otp_expired_exception_when_otp_is_expired() {
        // given
        String code = issueAndReadCode();
        clock.advance(OTP_VALIDITY.plusSeconds(1));

        // when
        Throwable thrown = catchThrowable(() -> otpChallenge.consume(EMAIL, OtpCode.of(code)));

        // then
        assertThat(thrown).isInstanceOf(OtpExpiredException.class);
    }

    @Test
    void should_throw_otp_expired_exception_when_otp_already_consumed() {
        // given
        String code = issueAndReadCode();
        otpChallenge.consume(EMAIL, OtpCode.of(code));

        // when
        Throwable thrown = catchThrowable(() -> otpChallenge.consume(EMAIL, OtpCode.of(code)));

        // then
        assertThat(thrown).isInstanceOf(OtpExpiredException.class);
    }
}
