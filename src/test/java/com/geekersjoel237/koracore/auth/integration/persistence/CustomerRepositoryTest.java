package com.geekersjoel237.koracore.auth.integration.persistence;

import com.geekersjoel237.koracore.auth.adapters.out.persistence.JpaCustomerRepository;
import com.geekersjoel237.koracore.auth.domain.enums.Role;
import com.geekersjoel237.koracore.auth.domain.model.Customer;
import com.geekersjoel237.koracore.auth.domain.model.User;
import com.geekersjoel237.koracore.auth.ports.out.security.CustomerPinEncoder;
import com.geekersjoel237.koracore.shared.domain.vo.Id;
import com.geekersjoel237.koracore.shared.domain.vo.PhoneNumber;
import com.geekersjoel237.koracore.auth.adapters.out.persistence.entities.CustomerEntity;
import com.geekersjoel237.koracore.auth.adapters.out.persistence.entities.UserEntity;
import com.geekersjoel237.koracore.auth.adapters.out.persistence.repository.SpringDataCustomerRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.Optional;
import com.geekersjoel237.koracore.shared.domain.vo.Pin;
import com.geekersjoel237.koracore.shared.integration.persistence.AbstractRepositoryTest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class CustomerRepositoryTest extends AbstractRepositoryTest {

    @Autowired
    private JpaCustomerRepository repository;

    @Autowired
    private SpringDataCustomerRepository jpaRepository;

    @Autowired
    private CustomerPinEncoder pinEncoder;

    private Customer buildAndSave(String email, String prefix, String number) {
        Id id = Id.generate();
        User user = User.create(id, "Test User", email, Role.CUSTOMER);
        PhoneNumber phone = PhoneNumber.of(prefix, number);
        Customer customer = Customer.create(user, phone, Pin.of("1234"), pinEncoder);
        repository.save(customer);
        return customer;
    }

    @Test
    void should_persist_and_return_intact_round_trip() {
        // given
        Customer customer = buildAndSave("alice@example.com", "+225", "07000000001");
        Id id = customer.snapshot().customerId();

        // when
        Optional<Customer> found = repository.findById(id);

        // then
        assertThat(found).isPresent();
        Customer.Snapshot snap = found.get().snapshot();
        assertThat(snap.customerId()).isEqualTo(id);
        assertThat(snap.user().email()).isEqualTo("alice@example.com");
        assertThat(snap.phoneNumber().fullNumber()).isEqualTo("+22507000000001");
    }

    @Test
    void should_find_customer_by_phone_number() {
        // given
        buildAndSave("bob@example.com", "+225", "07000000002");

        // when
        Optional<Customer> found = repository.findByPhoneNumber("+22507000000002");

        // then
        assertThat(found).isPresent();
        assertThat(found.get().snapshot().user().email()).isEqualTo("bob@example.com");
    }

    @Test
    void should_return_empty_when_phone_number_not_found() {
        // given
        String unknownPhone = "+22599999999999";

        // when
        Optional<Customer> found = repository.findByPhoneNumber(unknownPhone);

        // then
        assertThat(found).isEmpty();
    }

    @Test
    void should_find_customer_by_email() {
        // given
        buildAndSave("carol@example.com", "+225", "07000000003");

        // when
        Optional<Customer> found = repository.findByEmail("carol@example.com");

        // then
        assertThat(found).isPresent();
        assertThat(found.get().snapshot().phoneNumber().number()).isEqualTo("07000000003");
    }

    @Test
    void should_return_empty_when_email_not_found() {
        // given
        String unknownEmail = "ghost@example.com";

        // when
        Optional<Customer> found = repository.findByEmail(unknownEmail);

        // then
        assertThat(found).isEmpty();
    }

    @Test
    void should_throw_constraint_violation_when_phone_number_is_duplicated() {
        // given
        buildAndSave("dave@example.com", "+225", "07000000004");

        Id id2 = Id.generate();
        UserEntity user2 = UserEntity.builder()
                .fullName("Dave Clone")
                .email("dave2@example.com")
                .role(com.geekersjoel237.koracore.auth.domain.enums.Role.CUSTOMER)
                .status(com.geekersjoel237.koracore.auth.domain.enums.UserStatus.VERIFIED)
                .build();
        user2.setId(id2.value());

        CustomerEntity duplicate = CustomerEntity.builder()
                .user(user2)
                .phonePrefix("+225")
                .phoneNumber("07000000004")
                .hashedPin("hashed")
                .build();
        duplicate.setId(id2.value());

        // when
        Throwable thrown = catchThrowable(() -> jpaRepository.saveAndFlush(duplicate));

        // then
        assertThat(thrown)
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void should_throw_constraint_violation_when_email_is_duplicated() {
        // given
        buildAndSave("eve@example.com", "+225", "07000000005");

        Id id2 = Id.generate();
        UserEntity user2 = UserEntity.builder()
                .fullName("Eve Clone")
                .email("eve@example.com")
                .role(com.geekersjoel237.koracore.auth.domain.enums.Role.CUSTOMER)
                .status(com.geekersjoel237.koracore.auth.domain.enums.UserStatus.VERIFIED)
                .build();
        user2.setId(id2.value());

        CustomerEntity duplicate = CustomerEntity.builder()
                .user(user2)
                .phonePrefix("+225")
                .phoneNumber("07000000099")
                .hashedPin("hashed")
                .build();
        duplicate.setId(id2.value());

        // when
        Throwable thrown = catchThrowable(() -> jpaRepository.saveAndFlush(duplicate));

        // then
        assertThat(thrown)
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void should_store_hashed_pin_not_plaintext() {
        // given
        Customer customer = buildAndSave("frank@example.com", "+225", "07000000006");
        Id id = customer.snapshot().customerId();

        // when
        CustomerEntity entity = jpaRepository.findById(id.value()).orElseThrow();

        // then
        assertThat(entity.getHashedPin()).isNotEqualTo("1234");
        assertThat(entity.getHashedPin()).isNotBlank();
        assertThat(pinEncoder.matches(Pin.of("1234"), entity.getHashedPin())).isTrue();
    }
}