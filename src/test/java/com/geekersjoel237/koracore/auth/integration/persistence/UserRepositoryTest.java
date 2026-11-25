package com.geekersjoel237.koracore.auth.integration.persistence;

import com.geekersjoel237.koracore.auth.adapters.out.persistence.JpaUserRepository;
import com.geekersjoel237.koracore.auth.domain.enums.Role;
import com.geekersjoel237.koracore.auth.domain.model.User;
import com.geekersjoel237.koracore.shared.domain.vo.Id;
import com.geekersjoel237.koracore.auth.adapters.out.persistence.entities.UserEntity;
import com.geekersjoel237.koracore.auth.adapters.out.persistence.repository.SpringDataUserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.Optional;
import com.geekersjoel237.koracore.shared.integration.persistence.AbstractRepositoryTest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class UserRepositoryTest extends AbstractRepositoryTest {

    @Autowired
    private JpaUserRepository repository;

    @Autowired
    private SpringDataUserRepository jpaRepository;

    @Test
    void should_persist_and_return_intact_round_trip() {
        // given
        Id id = Id.generate();
        User user = User.create(id, "Grace Hopper", "grace@example.com", Role.CUSTOMER);

        // when
        repository.save(user);

        // then
        Optional<User> found = repository.findById(id);
        assertThat(found).isPresent();
        User.Snapshot snap = found.get().snapshot();
        assertThat(snap.id()).isEqualTo(id);
        assertThat(snap.fullName()).isEqualTo("Grace Hopper");
        assertThat(snap.email()).isEqualTo("grace@example.com");
        assertThat(snap.role()).isEqualTo(Role.CUSTOMER);
    }

    @Test
    void should_return_empty_when_user_not_found() {
        // given
        Id unknown = Id.generate();

        // when
        Optional<User> found = repository.findById(unknown);

        // then
        assertThat(found).isEmpty();
    }

    @Test
    void should_throw_constraint_violation_when_email_is_duplicated() {
        // given
        Id id1 = Id.generate();
        User user1 = User.create(id1, "Alan Turing", "turing@example.com", Role.CUSTOMER);
        repository.save(user1);

        UserEntity duplicate = UserEntity.builder()
                .fullName("Alan Turing Clone")
                .email("turing@example.com")
                .role(Role.CUSTOMER)
                .status(com.geekersjoel237.koracore.auth.domain.enums.UserStatus.VERIFIED)
                .build();
        duplicate.setId(Id.generate().value());

        // when
        Throwable thrown = catchThrowable(() -> jpaRepository.saveAndFlush(duplicate));

        // then
        assertThat(thrown)
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}