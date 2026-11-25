package com.geekersjoel237.koracore.auth.integration.persistence;

import com.geekersjoel237.koracore.auth.domain.enums.Role;
import com.geekersjoel237.koracore.auth.domain.enums.UserStatus;
import com.geekersjoel237.koracore.shared.integration.persistence.AbstractRepositoryTest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static com.geekersjoel237.koracore.shared.integration.persistence.EnumColumnConstraint.allowedValues;
import static com.geekersjoel237.koracore.shared.integration.persistence.EnumColumnConstraint.namesOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class EnumColumnConstraintsDbTest extends AbstractRepositoryTest {

    @PersistenceContext
    private EntityManager em;

    @Test
    void should_accept_exactly_the_roles_in_users_role() {
        // given
        var expected = namesOf(Role.values());

        // when
        var allowed = allowedValues(em, "users", "ck_users_role");

        // then
        assertThat(allowed).isEqualTo(expected);
    }

    @Test
    void should_accept_exactly_the_user_statuses_in_users_status() {
        // given
        var expected = namesOf(UserStatus.values());

        // when
        var allowed = allowedValues(em, "users", "ck_users_status");

        // then
        assertThat(allowed).isEqualTo(expected);
    }

    @Test
    void should_refuse_a_status_the_domain_does_not_define() {
        // given
        String value = "SHADOW_BANNED";

        // when
        Throwable thrown = catchThrowable(() -> insertUserWithStatus(value));

        // then
        assertThat(thrown)
                .hasStackTraceContaining("violates check constraint")
                .describedAs("native SQL: the row has to reach the database for the constraint to say no")
                .hasStackTraceContaining("ck_users_status");
    }

    private void insertUserWithStatus(String status) {
        String id = UUID.randomUUID().toString();
        em.createNativeQuery("""
                        INSERT INTO users
                            (id, full_name, email, role, status, created_at, updated_at)
                        VALUES
                            (:id, 'Constraint Probe', :email, 'CUSTOMER', :status, now(), now())
                        """)
                .setParameter("id", id)
                .setParameter("email", id + "@example.com")
                .setParameter("status", status)
                .executeUpdate();
    }
}
