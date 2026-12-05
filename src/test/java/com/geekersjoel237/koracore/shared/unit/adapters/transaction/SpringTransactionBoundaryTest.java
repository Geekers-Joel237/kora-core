package com.geekersjoel237.koracore.shared.unit.adapters.transaction;

import com.geekersjoel237.koracore.shared.adapters.out.transaction.SpringTransactionBoundary;
import com.geekersjoel237.koracore.shared.application.transaction.ConcurrentUpdateException;
import com.geekersjoel237.koracore.shared.domain.exception.BusinessException;
import com.geekersjoel237.koracore.shared.unit.doubles.NoopTransactionManager;
import com.geekersjoel237.koracore.shared.unit.doubles.RecordingTransactionManager;
import com.geekersjoel237.koracore.shared.unit.doubles.ThrowingTransactionManager;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class SpringTransactionBoundaryTest {

    @Test
    void should_return_the_value_produced_inside_the_boundary() {
        // given
        var boundary = new SpringTransactionBoundary(new NoopTransactionManager());

        // when
        String value = boundary.execute(() -> "settled");

        // then
        assertThat(value).isEqualTo("settled");
    }

    @Nested
    class WhatBecomesPermanent {

        @Test
        void should_commit_when_the_work_returns() {
            // given
            var manager = new RecordingTransactionManager();
            var boundary = new SpringTransactionBoundary(manager);

            // when
            boundary.execute(() -> "done");

            // then
            assertThat(manager.committed()).isEqualTo(1);
            assertThat(manager.rolledBack()).isZero();
        }

        @Test
        void should_roll_back_when_the_domain_refuses() {
            // given
            var manager = new RecordingTransactionManager();
            var boundary = new SpringTransactionBoundary(manager);

            // when
            Throwable thrown = catchThrowable(() -> boundary.<String>execute(() -> {
                throw new Refused("balance is 0, required 5000");
            }));

            // then
            assertThat(thrown).isInstanceOf(BusinessException.class);
            assertThat(manager.rolledBack())
                    .describedAs("throwing is the only way a use case can abort; a refusal undoes what it wrote")
                    .isEqualTo(1);
            assertThat(manager.committed()).isZero();
        }

        @Test
        void should_roll_back_on_any_other_runtime_failure() {
            // given
            var manager = new RecordingTransactionManager();
            var boundary = new SpringTransactionBoundary(manager);

            // when
            Throwable thrown = catchThrowable(() -> boundary.<String>execute(() -> {
                throw new IllegalStateException("a bug, not a rule");
            }));

            // then
            assertThat(thrown).isInstanceOf(IllegalStateException.class);
            assertThat(manager.rolledBack())
                    .describedAs("a bug is not a reason to commit half a transfer")
                    .isEqualTo(1);
            assertThat(manager.committed()).isZero();
        }

        @Test
        void should_roll_back_on_an_error() {
            // given
            var manager = new RecordingTransactionManager();
            var boundary = new SpringTransactionBoundary(manager);

            // when
            Throwable thrown = catchThrowable(() -> boundary.<String>execute(() -> {
                throw new StackOverflowError("deep recursion");
            }));

            // then
            assertThat(thrown).isInstanceOf(StackOverflowError.class);
            assertThat(manager.rolledBack()).isEqualTo(1);
            assertThat(manager.committed()).isZero();
        }

        @Test
        void should_open_one_transaction_per_call() {
            // given
            var manager = new RecordingTransactionManager();
            var boundary = new SpringTransactionBoundary(manager);

            // when
            boundary.execute(() -> "first");
            boundary.execute(() -> "second");

            // then
            assertThat(manager.started()).isEqualTo(2);
            assertThat(manager.committed()).isEqualTo(2);
        }
    }

    @Nested
    class WhatTheFailuresAreCalled {

        @Test
        void should_translate_a_stale_version_into_a_concurrent_update() {
            // given
            var boundary = new SpringTransactionBoundary(new ThrowingTransactionManager(
                    new ObjectOptimisticLockingFailureException("stale version", null)));

            // when
            Throwable thrown = catchThrowable(() -> boundary.execute(() -> "unreachable"));

            // then
            assertThat(thrown)
                    .isInstanceOf(ConcurrentUpdateException.class)
                    .hasCauseInstanceOf(ObjectOptimisticLockingFailureException.class);
        }

        @Test
        void should_translate_a_deadlock_into_a_concurrent_update() {
            // given
            var boundary = new SpringTransactionBoundary(new ThrowingTransactionManager(
                    new CannotAcquireLockException("deadlock detected")));

            // when
            Throwable thrown = catchThrowable(() -> boundary.execute(() -> "unreachable"));

            // then
            assertThat(thrown)
                    .describedAs("a pessimistic failure, SQLSTATE 40P01, must be retried like an optimistic one")
                    .isInstanceOf(ConcurrentUpdateException.class)
                    .hasCauseInstanceOf(CannotAcquireLockException.class);
        }

        @Test
        void should_let_a_business_failure_through_untouched() {
            // given
            var boundary = new SpringTransactionBoundary(new NoopTransactionManager());

            // when
            Throwable thrown = catchThrowable(() -> boundary.<String>execute(() -> {
                throw new Refused("balance is 0, required 5000");
            }));

            // then
            assertThat(thrown)
                    .describedAs("only concurrency failures are translated")
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("balance is 0, required 5000");
        }
    }

    private static final class Refused extends BusinessException {

        private Refused(String message) {
            super(message);
        }

        @Override
        public String code() {
            return "REFUSED";
        }
    }
}
