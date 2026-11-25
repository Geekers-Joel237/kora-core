package com.geekersjoel237.koracore.payment.unit.domain.transaction;

import com.geekersjoel237.koracore.payment.domain.enums.CustomerStatus;
import com.geekersjoel237.koracore.payment.domain.model.state.TransactionState;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.geekersjoel237.koracore.payment.domain.model.state.TransactionState.*;
import static org.assertj.core.api.Assertions.assertThat;

class CustomerStatusTest {

    private static Map<TransactionState, CustomerStatus> statusesOf(TransactionState... states) {
        Map<TransactionState, CustomerStatus> statuses = new LinkedHashMap<>();
        for (TransactionState state : states)
            statuses.put(state, CustomerStatus.of(state));
        return statuses;
    }

    @Test
    void should_show_pending_until_the_provider_captured() {
        // given
        TransactionState[] beforeCapture = {INITIALIZED, AUTHORIZED, UNKNOWN};

        // when
        Map<TransactionState, CustomerStatus> statuses = statusesOf(beforeCapture);

        // then
        assertThat(statuses.values()).containsOnly(CustomerStatus.PENDING);
    }

    @Test
    void should_show_completed_from_capture_onwards() {
        // given
        TransactionState[] fromCapture = {CAPTURED, SETTLEMENT_PENDING, SETTLED, COMPLETED};

        // when
        Map<TransactionState, CustomerStatus> statuses = statusesOf(fromCapture);

        // then
        assertThat(statuses.values()).containsOnly(CustomerStatus.COMPLETED);
    }

    @Test
    void should_show_completed_when_only_the_settlement_failed() {
        // given
        TransactionState settlementFailed = SETTLEMENT_FAILED;

        // when
        CustomerStatus status = CustomerStatus.of(settlementFailed);

        // then
        assertThat(status)
                .describedAs("settlement is between Kora and the provider: the customer's money already moved")
                .isEqualTo(CustomerStatus.COMPLETED);
    }

    @Test
    void should_show_failed_when_nothing_moved() {
        // given
        TransactionState[] nothingMoved = {FAILED, AUTHORIZATION_FAILED, CAPTURE_FAILED};

        // when
        Map<TransactionState, CustomerStatus> statuses = statusesOf(nothingMoved);

        // then
        assertThat(statuses.values()).containsOnly(CustomerStatus.FAILED);
    }

    @Test
    void should_show_refunded_after_a_reversal() {
        // given
        TransactionState reversed = REVERSED;

        // when
        CustomerStatus status = CustomerStatus.of(reversed);

        // then
        assertThat(status).isEqualTo(CustomerStatus.REFUNDED);
    }

    @Test
    void should_list_the_states_behind_each_status_for_filtering() {
        // given
        CustomerStatus failed = CustomerStatus.FAILED;
        CustomerStatus refunded = CustomerStatus.REFUNDED;

        // when
        var failedStates = failed.states();
        var refundedStates = refunded.states();

        // then
        assertThat(failedStates).containsExactlyInAnyOrder(FAILED, AUTHORIZATION_FAILED, CAPTURE_FAILED);
        assertThat(refundedStates).containsExactly(REVERSED);
    }

    @Test
    void should_give_every_declared_state_exactly_one_status() {
        // given
        List<TransactionState> declared = declaredStates();

        // when
        Map<String, Long> ownersPerState = new LinkedHashMap<>();
        for (TransactionState state : declared)
            ownersPerState.put(state.name(), Arrays.stream(CustomerStatus.values())
                    .filter(status -> status.states().contains(state))
                    .count());

        // then
        assertThat(ownersPerState.values())
                .describedAs("a state added to TransactionState fails here until someone decides what the customer sees: %s", ownersPerState)
                .containsOnly(1L);
    }

    private static List<TransactionState> declaredStates() {
        return Arrays.stream(TransactionState.class.getDeclaredFields())
                .filter(field -> Modifier.isStatic(field.getModifiers()))
                .filter(field -> field.getType() == TransactionState.class)
                .map(CustomerStatusTest::read)
                .toList();
    }

    private static TransactionState read(Field field) {
        try {
            return (TransactionState) field.get(null);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }
}
