package com.geekersjoel237.koracore.auth.unit.domain;

import com.geekersjoel237.koracore.auth.domain.enums.Role;
import com.geekersjoel237.koracore.auth.domain.enums.UserStatus;
import com.geekersjoel237.koracore.auth.domain.exception.UserNotActiveException;
import com.geekersjoel237.koracore.auth.domain.model.User;
import com.geekersjoel237.koracore.shared.domain.vo.Id;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class UserTest {

    private static final Id VALID_ID = new Id("001");
    private static final String FULL_NAME = "John Doe";
    private static final String EMAIL = "john@example.com";
    private static final Role ROLE = Role.CUSTOMER;

    private static User aUser() {
        return User.create(VALID_ID, FULL_NAME, EMAIL, ROLE);
    }

    @Test
    void should_create_user_with_verified_status_by_default() {
        // given
        Id id = VALID_ID;

        // when
        User user = User.create(id, FULL_NAME, EMAIL, ROLE);

        // then
        assertThat(user.snapshot().status()).isEqualTo(UserStatus.VERIFIED);
    }

    @Test
    void should_throw_when_id_is_null() {
        // given
        Id noId = null;

        // when
        Throwable thrown = catchThrowable(() -> User.create(noId, FULL_NAME, EMAIL, ROLE));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_throw_when_fullname_is_blank() {
        // given
        String blank = "";

        // when
        Throwable thrown = catchThrowable(() -> User.create(VALID_ID, blank, EMAIL, ROLE));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_throw_when_email_is_invalid() {
        // given
        String invalid = "not-an-email";

        // when
        Throwable thrown = catchThrowable(() -> User.create(VALID_ID, FULL_NAME, invalid, ROLE));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_throw_when_role_is_null() {
        // given
        Role noRole = null;

        // when
        Throwable thrown = catchThrowable(() -> User.create(VALID_ID, FULL_NAME, EMAIL, noRole));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_return_true_when_user_is_active() {
        // given
        User user = aUser();

        // when
        boolean active = user.isActive();

        // then
        assertThat(active).isTrue();
    }

    @Test
    void should_return_false_when_user_is_suspended() {
        // given
        User user = aUser();

        // when
        user.suspend();

        // then
        assertThat(user.isActive()).isFalse();
    }

    @Test
    void should_return_true_when_user_is_suspended() {
        // given
        User user = aUser();

        // when
        user.suspend();

        // then
        assertThat(user.isSuspended()).isTrue();
    }

    @Test
    void should_let_an_active_user_through_require_active() {
        // given
        User user = aUser();

        // when
        Throwable thrown = catchThrowable(user::requireActiveOrThrowException);

        // then
        assertThat(thrown).isNull();
    }

    @Test
    void should_stop_a_suspended_user_at_require_active() {
        // given
        User user = aUser();
        user.suspend();

        // when
        Throwable thrown = catchThrowable(user::requireActiveOrThrowException);

        // then
        assertThat(thrown).isInstanceOf(UserNotActiveException.class);
    }

    @Test
    void should_return_true_when_user_is_verified_after_verify() {
        // given
        User user = aUser();
        user.suspend();

        // when
        user.verify();

        // then
        assertThat(user.isActive()).isTrue();
    }

    @Test
    void should_reconstruct_user_from_snapshot_without_validation() {
        // given
        User original = aUser();

        // when
        User rebuilt = User.createFromSnapshot(original.snapshot());

        // then
        assertThat(rebuilt.snapshot()).isEqualTo(original.snapshot());
    }

    @Test
    void should_reconstruct_suspended_user_from_snapshot() {
        // given
        User user = aUser();
        user.suspend();

        // when
        User rebuilt = User.createFromSnapshot(user.snapshot());

        // then
        assertThat(rebuilt.snapshot().status()).isEqualTo(UserStatus.SUSPENDED);
    }
}
