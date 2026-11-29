package com.geekersjoel237.koracore.payment.unit.domain.transaction;

import com.geekersjoel237.koracore.payment.domain.model.state.TransactionState;
import com.geekersjoel237.koracore.payment.domain.exception.InvalidStateTransitionException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TransactionStateTest {

    @Test
    void should_allow_transition_from_initialized_to_authorized() {
        assertDoesNotThrow(() -> TransactionState.INITIALIZED.transitionTo(TransactionState.AUTHORIZED));
    }

    @Test
    void should_throw_when_transitioning_from_initialized_to_completed() {
        assertThrows(InvalidStateTransitionException.class,
                () -> TransactionState.INITIALIZED.transitionTo(TransactionState.COMPLETED));
    }

    @Test
    void should_allow_transition_from_initialized_to_failed() {
        assertDoesNotThrow(() -> TransactionState.INITIALIZED.transitionTo(TransactionState.FAILED));
    }

    @Test
    void should_allow_transition_from_authorized_to_captured() {
        assertDoesNotThrow(() -> TransactionState.AUTHORIZED.transitionTo(TransactionState.CAPTURED));
    }

    @Test
    void should_allow_transition_from_authorized_to_failed() {
        assertDoesNotThrow(() -> TransactionState.AUTHORIZED.transitionTo(TransactionState.FAILED));
    }

    @Test
    void should_allow_transition_from_authorized_to_authorization_failed() {
        assertDoesNotThrow(() -> TransactionState.AUTHORIZED.transitionTo(TransactionState.AUTHORIZATION_FAILED));
    }

    @Test
    void should_allow_transition_from_authorized_to_reversed() {
        assertDoesNotThrow(() -> TransactionState.AUTHORIZED.transitionTo(TransactionState.REVERSED));
    }

    @Test
    void should_throw_when_transitioning_from_authorized_to_completed() {
        assertThrows(InvalidStateTransitionException.class,
                () -> TransactionState.AUTHORIZED.transitionTo(TransactionState.COMPLETED));
    }

    @Test
    void should_allow_transition_from_captured_to_settlement_pending() {
        assertDoesNotThrow(() -> TransactionState.CAPTURED.transitionTo(TransactionState.SETTLEMENT_PENDING));
    }

    @Test
    void should_allow_transition_from_captured_to_capture_failed() {
        assertDoesNotThrow(() -> TransactionState.CAPTURED.transitionTo(TransactionState.CAPTURE_FAILED));
    }

    @Test
    void should_allow_transition_from_captured_to_reversed() {
        assertDoesNotThrow(() -> TransactionState.CAPTURED.transitionTo(TransactionState.REVERSED));
    }

    @Test
    void should_throw_when_transitioning_from_captured_to_completed() {
        assertThrows(InvalidStateTransitionException.class,
                () -> TransactionState.CAPTURED.transitionTo(TransactionState.COMPLETED));
    }

    @Test
    void should_allow_transition_from_settlement_pending_to_settled() {
        assertDoesNotThrow(() -> TransactionState.SETTLEMENT_PENDING.transitionTo(TransactionState.SETTLED));
    }

    @Test
    void should_allow_transition_from_settlement_pending_to_settlement_failed() {
        assertDoesNotThrow(() -> TransactionState.SETTLEMENT_PENDING.transitionTo(TransactionState.SETTLEMENT_FAILED));
    }

    @Test
    void should_throw_when_transitioning_from_settlement_pending_to_completed() {
        assertThrows(InvalidStateTransitionException.class,
                () -> TransactionState.SETTLEMENT_PENDING.transitionTo(TransactionState.COMPLETED));
    }

    @Test
    void should_allow_transition_from_settled_to_completed() {
        assertDoesNotThrow(() -> TransactionState.SETTLED.transitionTo(TransactionState.COMPLETED));
    }

    @Test
    void should_throw_when_transitioning_from_settled_to_failed() {
        assertThrows(InvalidStateTransitionException.class,
                () -> TransactionState.SETTLED.transitionTo(TransactionState.FAILED));
    }

    @Test
    void should_throw_when_transitioning_from_completed_to_authorized() {
        assertThrows(InvalidStateTransitionException.class,
                () -> TransactionState.COMPLETED.transitionTo(TransactionState.AUTHORIZED));
    }

    @Test
    void should_throw_when_transitioning_from_completed_to_failed() {
        assertThrows(InvalidStateTransitionException.class,
                () -> TransactionState.COMPLETED.transitionTo(TransactionState.FAILED));
    }

    @Test
    void should_throw_when_transitioning_from_failed_to_authorized() {
        assertThrows(InvalidStateTransitionException.class,
                () -> TransactionState.FAILED.transitionTo(TransactionState.AUTHORIZED));
    }

    @Test
    void should_throw_when_transitioning_from_failed_to_completed() {
        assertThrows(InvalidStateTransitionException.class,
                () -> TransactionState.FAILED.transitionTo(TransactionState.COMPLETED));
    }

    @Test
    void should_throw_when_transitioning_from_authorization_failed_to_authorized() {
        assertThrows(InvalidStateTransitionException.class,
                () -> TransactionState.AUTHORIZATION_FAILED.transitionTo(TransactionState.AUTHORIZED));
    }

    @Test
    void should_throw_when_transitioning_from_capture_failed_to_captured() {
        assertThrows(InvalidStateTransitionException.class,
                () -> TransactionState.CAPTURE_FAILED.transitionTo(TransactionState.CAPTURED));
    }

    @Test
    void should_throw_when_transitioning_from_settlement_failed_to_settled() {
        assertThrows(InvalidStateTransitionException.class,
                () -> TransactionState.SETTLEMENT_FAILED.transitionTo(TransactionState.SETTLED));
    }

    @Test
    void should_throw_when_transitioning_from_reversed_to_authorized() {
        assertThrows(InvalidStateTransitionException.class,
                () -> TransactionState.REVERSED.transitionTo(TransactionState.AUTHORIZED));
    }

    @Test
    void should_return_next_state_on_valid_transition() {
        TransactionState result = TransactionState.INITIALIZED.transitionTo(TransactionState.AUTHORIZED);
        assertEquals(TransactionState.AUTHORIZED, result);
    }

    @Test
    void should_return_completed_after_settled_transitions_to_completed() {
        TransactionState result = TransactionState.SETTLED.transitionTo(TransactionState.COMPLETED);
        assertEquals(TransactionState.COMPLETED, result);
    }

    @Test
    void non_terminal_states_should_return_false_for_isTerminal() {
        assertFalse(TransactionState.INITIALIZED.isTerminal());
        assertFalse(TransactionState.AUTHORIZED.isTerminal());
        assertFalse(TransactionState.CAPTURED.isTerminal());
        assertFalse(TransactionState.SETTLEMENT_PENDING.isTerminal());
        assertFalse(TransactionState.SETTLED.isTerminal());
        assertFalse(TransactionState.UNKNOWN.isTerminal());
    }

    @Test
    void terminal_states_should_return_true_for_isTerminal() {
        assertTrue(TransactionState.COMPLETED.isTerminal());
        assertTrue(TransactionState.FAILED.isTerminal());
        assertTrue(TransactionState.AUTHORIZATION_FAILED.isTerminal());
        assertTrue(TransactionState.CAPTURE_FAILED.isTerminal());
        assertTrue(TransactionState.SETTLEMENT_FAILED.isTerminal());
        assertTrue(TransactionState.REVERSED.isTerminal());
    }

    @Test
    void should_allow_transition_from_initialized_to_unknown() {
        assertDoesNotThrow(() -> TransactionState.INITIALIZED.transitionTo(TransactionState.UNKNOWN));
    }

    @Test
    void should_allow_transition_from_authorized_to_unknown() {
        assertDoesNotThrow(() -> TransactionState.AUTHORIZED.transitionTo(TransactionState.UNKNOWN));
    }

    @Test
    void should_throw_when_transitioning_from_captured_to_unknown() {
        assertThrows(InvalidStateTransitionException.class,
                () -> TransactionState.CAPTURED.transitionTo(TransactionState.UNKNOWN));
    }

    @Test
    void should_throw_an_invalid_state_transition_when_leaving_unknown_for_an_unlisted_state() {
        assertThrows(InvalidStateTransitionException.class,
                () -> TransactionState.UNKNOWN.transitionTo(TransactionState.COMPLETED));
    }

    @Test
    void should_throw_when_leaving_unknown_for_authorized_or_captured() {
        assertThrows(InvalidStateTransitionException.class,
                () -> TransactionState.UNKNOWN.transitionTo(TransactionState.AUTHORIZED));
        assertThrows(InvalidStateTransitionException.class,
                () -> TransactionState.UNKNOWN.transitionTo(TransactionState.CAPTURED));
    }

    @Test
    void a_refused_transition_names_both_states_and_nothing_internal() {
        InvalidStateTransitionException refused = assertThrows(InvalidStateTransitionException.class,
                () -> TransactionState.REVERSED.transitionTo(TransactionState.COMPLETED));

        assertEquals("Invalid state transition: REVERSED → COMPLETED", refused.getMessage());
    }
}
