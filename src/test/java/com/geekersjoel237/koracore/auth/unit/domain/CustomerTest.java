package com.geekersjoel237.koracore.auth.unit.domain;

import com.geekersjoel237.koracore.auth.domain.enums.Role;
import com.geekersjoel237.koracore.auth.domain.model.Customer;
import com.geekersjoel237.koracore.auth.domain.model.User;
import com.geekersjoel237.koracore.auth.ports.out.security.CustomerPinEncoder;
import com.geekersjoel237.koracore.shared.domain.vo.Id;
import com.geekersjoel237.koracore.shared.domain.vo.PhoneNumber;
import com.geekersjoel237.koracore.shared.domain.vo.Pin;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class CustomerTest {

    private static final CustomerPinEncoder ENCODER = new CustomerPinEncoder() {
        @Override
        public String encode(Pin pin) {
            return "HASHED:" + pin.value();
        }

        @Override
        public boolean matches(Pin pin, String encodedPin) {
            return ("HASHED:" + pin.value()).equals(encodedPin);
        }
    };

    private User user;
    private PhoneNumber phoneNumber;

    @BeforeEach
    void setUp() {
        user = User.create(new Id("u-001"), "Jane Doe", "jane@example.com", Role.CUSTOMER);
        phoneNumber = PhoneNumber.of("+225", "0700000000");
    }

    private Customer customerWithPin(String pin) {
        return Customer.create(user, phoneNumber, Pin.of(pin), ENCODER);
    }

    @Test
    void should_create_customer_with_hashed_pin() {
        // given
        Pin pin = Pin.of("1234");

        // when
        Customer customer = Customer.create(user, phoneNumber, pin, ENCODER);

        // then
        assertThat(customer.snapshot().hashedPin()).isNotEqualTo("1234");
    }

    @Test
    void should_delegate_id_to_user() {
        // given
        Id userId = user.snapshot().id();

        // when
        Customer customer = customerWithPin("1234");

        // then
        assertThat(customer.snapshot().customerId()).isEqualTo(userId);
    }

    @Test
    void should_delegate_active_status_to_user() {
        // given
        boolean userActive = user.isActive();

        // when
        Customer customer = customerWithPin("1234");

        // then
        assertThat(customer.isActive()).isEqualTo(userActive);
    }

    @Test
    void should_delegate_suspended_status_to_user() {
        // given
        Customer customer = customerWithPin("1234");

        // when
        user.suspend();

        // then
        assertThat(customer.isSuspended()).isTrue();
    }

    @Test
    void should_return_true_when_pin_matches() {
        // given
        Customer customer = customerWithPin("1234");

        // when
        boolean matches = customer.matchesPin(Pin.of("1234"), ENCODER);

        // then
        assertThat(matches).isTrue();
    }

    @Test
    void should_return_false_when_pin_does_not_match() {
        // given
        Customer customer = customerWithPin("1234");

        // when
        boolean matches = customer.matchesPin(Pin.of("9999"), ENCODER);

        // then
        assertThat(matches).isFalse();
    }

    @Test
    void should_throw_when_user_is_null() {
        // given
        User noUser = null;

        // when
        Throwable thrown = catchThrowable(() -> Customer.create(noUser, phoneNumber, Pin.of("1234"), ENCODER));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_throw_when_phone_number_is_null() {
        // given
        PhoneNumber noPhone = null;

        // when
        Throwable thrown = catchThrowable(() -> Customer.create(user, noPhone, Pin.of("1234"), ENCODER));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_throw_when_pin_is_null() {
        // given
        Pin noPin = null;

        // when
        Throwable thrown = catchThrowable(() -> Customer.create(user, phoneNumber, noPin, ENCODER));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_throw_when_pin_is_blank() {
        // given
        String blank = "";

        // when
        Throwable thrown = catchThrowable(() -> Customer.create(user, phoneNumber, Pin.of(blank), ENCODER));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_reconstruct_customer_from_snapshot_without_validation() {
        // given
        Customer original = customerWithPin("1234");

        // when
        Customer rebuilt = Customer.createFromSnapshot(original.snapshot());

        // then
        assertThat(rebuilt.snapshot().customerId()).isEqualTo(original.snapshot().customerId());
    }
}
