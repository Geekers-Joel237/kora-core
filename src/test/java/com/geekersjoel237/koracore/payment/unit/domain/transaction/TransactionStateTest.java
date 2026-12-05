package com.geekersjoel237.koracore.payment.unit.domain.transaction;

import com.geekersjoel237.koracore.payment.domain.model.state.TransactionState;
import com.geekersjoel237.koracore.payment.domain.exception.InvalidStateTransitionException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class TransactionStateTest {

    @Test
    void should_allow_transition_from_initialized_to_authorized() {
        // given
        TransactionState from = TransactionState.INITIALIZED;

        // when
        Throwable thrown = catchThrowable(() -> from.transitionTo(TransactionState.AUTHORIZED));

        // then
        assertThat(thrown).isNull();
    }

    @Test
    void should_throw_when_transitioning_from_initialized_to_completed() {
        // given
        TransactionState from = TransactionState.INITIALIZED;

        // when
        Throwable thrown = catchThrowable(() -> from.transitionTo(TransactionState.COMPLETED));

        // then
        assertThat(thrown).isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void should_allow_transition_from_initialized_to_failed() {
        // given
        TransactionState from = TransactionState.INITIALIZED;

        // when
        Throwable thrown = catchThrowable(() -> from.transitionTo(TransactionState.FAILED));

        // then
        assertThat(thrown).isNull();
    }

    @Test
    void should_allow_transition_from_authorized_to_captured() {
        // given
        TransactionState from = TransactionState.AUTHORIZED;

        // when
        Throwable thrown = catchThrowable(() -> from.transitionTo(TransactionState.CAPTURED));

        // then
        assertThat(thrown).isNull();
    }

    @Test
    void should_allow_transition_from_authorized_to_failed() {
        // given
        TransactionState from = TransactionState.AUTHORIZED;

        // when
        Throwable thrown = catchThrowable(() -> from.transitionTo(TransactionState.FAILED));

        // then
        assertThat(thrown).isNull();
    }

    @Test
    void should_allow_transition_from_authorized_to_authorization_failed() {
        // given
        TransactionState from = TransactionState.AUTHORIZED;

        // when
        Throwable thrown = catchThrowable(() -> from.transitionTo(TransactionState.AUTHORIZATION_FAILED));

        // then
        assertThat(thrown).isNull();
    }

    @Test
    void should_allow_transition_from_authorized_to_reversed() {
        // given
        TransactionState from = TransactionState.AUTHORIZED;

        // when
        Throwable thrown = catchThrowable(() -> from.transitionTo(TransactionState.REVERSED));

        // then
        assertThat(thrown).isNull();
    }

    @Test
    void should_throw_when_transitioning_from_authorized_to_completed() {
        // given
        TransactionState from = TransactionState.AUTHORIZED;

        // when
        Throwable thrown = catchThrowable(() -> from.transitionTo(TransactionState.COMPLETED));

        // then
        assertThat(thrown).isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void should_allow_transition_from_captured_to_settlement_pending() {
        // given
        TransactionState from = TransactionState.CAPTURED;

        // when
        Throwable thrown = catchThrowable(() -> from.transitionTo(TransactionState.SETTLEMENT_PENDING));

        // then
        assertThat(thrown).isNull();
    }

    @Test
    void should_allow_transition_from_captured_to_capture_failed() {
        // given
        TransactionState from = TransactionState.CAPTURED;

        // when
        Throwable thrown = catchThrowable(() -> from.transitionTo(TransactionState.CAPTURE_FAILED));

        // then
        assertThat(thrown).isNull();
    }

    @Test
    void should_allow_transition_from_captured_to_reversed() {
        // given
        TransactionState from = TransactionState.CAPTURED;

        // when
        Throwable thrown = catchThrowable(() -> from.transitionTo(TransactionState.REVERSED));

        // then
        assertThat(thrown).isNull();
    }

    @Test
    void should_throw_when_transitioning_from_captured_to_completed() {
        // given
        TransactionState from = TransactionState.CAPTURED;

        // when
        Throwable thrown = catchThrowable(() -> from.transitionTo(TransactionState.COMPLETED));

        // then
        assertThat(thrown).isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void should_allow_transition_from_settlement_pending_to_settled() {
        // given
        TransactionState from = TransactionState.SETTLEMENT_PENDING;

        // when
        Throwable thrown = catchThrowable(() -> from.transitionTo(TransactionState.SETTLED));

        // then
        assertThat(thrown).isNull();
    }

    @Test
    void should_allow_transition_from_settlement_pending_to_settlement_failed() {
        // given
        TransactionState from = TransactionState.SETTLEMENT_PENDING;

        // when
        Throwable thrown = catchThrowable(() -> from.transitionTo(TransactionState.SETTLEMENT_FAILED));

        // then
        assertThat(thrown).isNull();
    }

    @Test
    void should_throw_when_transitioning_from_settlement_pending_to_completed() {
        // given
        TransactionState from = TransactionState.SETTLEMENT_PENDING;

        // when
        Throwable thrown = catchThrowable(() -> from.transitionTo(TransactionState.COMPLETED));

        // then
        assertThat(thrown).isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void should_allow_transition_from_settled_to_completed() {
        // given
        TransactionState from = TransactionState.SETTLED;

        // when
        Throwable thrown = catchThrowable(() -> from.transitionTo(TransactionState.COMPLETED));

        // then
        assertThat(thrown).isNull();
    }

    @Test
    void should_throw_when_transitioning_from_settled_to_failed() {
        // given
        TransactionState from = TransactionState.SETTLED;

        // when
        Throwable thrown = catchThrowable(() -> from.transitionTo(TransactionState.FAILED));

        // then
        assertThat(thrown).isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void should_throw_when_transitioning_from_completed_to_authorized() {
        // given
        TransactionState from = TransactionState.COMPLETED;

        // when
        Throwable thrown = catchThrowable(() -> from.transitionTo(TransactionState.AUTHORIZED));

        // then
        assertThat(thrown).isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void should_throw_when_transitioning_from_completed_to_failed() {
        // given
        TransactionState from = TransactionState.COMPLETED;

        // when
        Throwable thrown = catchThrowable(() -> from.transitionTo(TransactionState.FAILED));

        // then
        assertThat(thrown).isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void should_throw_when_transitioning_from_failed_to_authorized() {
        // given
        TransactionState from = TransactionState.FAILED;

        // when
        Throwable thrown = catchThrowable(() -> from.transitionTo(TransactionState.AUTHORIZED));

        // then
        assertThat(thrown).isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void should_throw_when_transitioning_from_failed_to_completed() {
        // given
        TransactionState from = TransactionState.FAILED;

        // when
        Throwable thrown = catchThrowable(() -> from.transitionTo(TransactionState.COMPLETED));

        // then
        assertThat(thrown).isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void should_throw_when_transitioning_from_authorization_failed_to_authorized() {
        // given
        TransactionState from = TransactionState.AUTHORIZATION_FAILED;

        // when
        Throwable thrown = catchThrowable(() -> from.transitionTo(TransactionState.AUTHORIZED));

        // then
        assertThat(thrown).isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void should_throw_when_transitioning_from_capture_failed_to_captured() {
        // given
        TransactionState from = TransactionState.CAPTURE_FAILED;

        // when
        Throwable thrown = catchThrowable(() -> from.transitionTo(TransactionState.CAPTURED));

        // then
        assertThat(thrown).isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void should_throw_when_transitioning_from_settlement_failed_to_settled() {
        // given
        TransactionState from = TransactionState.SETTLEMENT_FAILED;

        // when
        Throwable thrown = catchThrowable(() -> from.transitionTo(TransactionState.SETTLED));

        // then
        assertThat(thrown).isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void should_throw_when_transitioning_from_reversed_to_authorized() {
        // given
        TransactionState from = TransactionState.REVERSED;

        // when
        Throwable thrown = catchThrowable(() -> from.transitionTo(TransactionState.AUTHORIZED));

        // then
        assertThat(thrown).isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void should_return_next_state_on_valid_transition() {
        // given
        TransactionState from = TransactionState.INITIALIZED;

        // when
        TransactionState result = from.transitionTo(TransactionState.AUTHORIZED);

        // then
        assertThat(result).isEqualTo(TransactionState.AUTHORIZED);
    }

    @Test
    void should_return_completed_after_settled_transitions_to_completed() {
        // given
        TransactionState from = TransactionState.SETTLED;

        // when
        TransactionState result = from.transitionTo(TransactionState.COMPLETED);

        // then
        assertThat(result).isEqualTo(TransactionState.COMPLETED);
    }

    @Test
    void should_not_be_terminal_while_the_payment_can_still_move() {
        // given
        List<TransactionState> moving = List.of(TransactionState.INITIALIZED, TransactionState.AUTHORIZED,
                TransactionState.CAPTURED, TransactionState.SETTLEMENT_PENDING, TransactionState.SETTLED,
                TransactionState.UNKNOWN);

        // when
        List<TransactionState> terminal = moving.stream().filter(TransactionState::isTerminal).toList();

        // then
        assertThat(terminal).isEmpty();
    }

    @Test
    void should_be_terminal_once_nothing_follows() {
        // given
        List<TransactionState> ended = List.of(TransactionState.COMPLETED, TransactionState.FAILED,
                TransactionState.AUTHORIZATION_FAILED, TransactionState.CAPTURE_FAILED,
                TransactionState.SETTLEMENT_FAILED, TransactionState.REVERSED);

        // when
        List<TransactionState> terminal = ended.stream().filter(TransactionState::isTerminal).toList();

        // then
        assertThat(terminal).containsExactlyElementsOf(ended);
    }

    @Test
    void should_allow_transition_from_initialized_to_unknown() {
        // given
        TransactionState from = TransactionState.INITIALIZED;

        // when
        Throwable thrown = catchThrowable(() -> from.transitionTo(TransactionState.UNKNOWN));

        // then
        assertThat(thrown).isNull();
    }

    @Test
    void should_allow_transition_from_authorized_to_unknown() {
        // given
        TransactionState from = TransactionState.AUTHORIZED;

        // when
        Throwable thrown = catchThrowable(() -> from.transitionTo(TransactionState.UNKNOWN));

        // then
        assertThat(thrown).isNull();
    }

    @Test
    void should_throw_when_transitioning_from_captured_to_unknown() {
        // given
        TransactionState from = TransactionState.CAPTURED;

        // when
        Throwable thrown = catchThrowable(() -> from.transitionTo(TransactionState.UNKNOWN));

        // then
        assertThat(thrown).isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void should_throw_an_invalid_state_transition_when_leaving_unknown_for_an_unlisted_state() {
        // given
        TransactionState from = TransactionState.UNKNOWN;

        // when
        Throwable thrown = catchThrowable(() -> from.transitionTo(TransactionState.COMPLETED));

        // then
        assertThat(thrown).isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void should_throw_when_leaving_unknown_for_authorized_or_captured() {
        // given
        TransactionState from = TransactionState.UNKNOWN;

        // when
        Throwable toAuthorized = catchThrowable(() -> from.transitionTo(TransactionState.AUTHORIZED));
        Throwable toCaptured = catchThrowable(() -> from.transitionTo(TransactionState.CAPTURED));

        // then
        assertThat(toAuthorized).isInstanceOf(InvalidStateTransitionException.class);
        assertThat(toCaptured).isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void should_name_both_states_and_nothing_internal_when_a_transition_is_refused() {
        // given
        TransactionState from = TransactionState.REVERSED;

        // when
        Throwable refused = catchThrowable(() -> from.transitionTo(TransactionState.COMPLETED));

        // then
        assertThat(refused)
                .isInstanceOf(InvalidStateTransitionException.class)
                .hasMessage("Invalid state transition: REVERSED → COMPLETED");
    }
}
