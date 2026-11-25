package com.geekersjoel237.koracore.shared.unit.adapters.store;

import com.geekersjoel237.koracore.shared.adapters.out.store.InMemoryExpiringStore;
import com.geekersjoel237.koracore.shared.ports.out.store.ExpiringStore;
import com.geekersjoel237.koracore.shared.unit.doubles.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class InMemoryExpiringStoreTest {

    private static final Instant NOON = Instant.parse("2026-01-01T12:00:00Z");
    private static final Duration FIVE_MINUTES = Duration.ofMinutes(5);

    private MutableClock clock;
    private ExpiringStore<String> store;

    @BeforeEach
    void setUp() {
        clock = MutableClock.at(NOON);
        store = new InMemoryExpiringStore<>(clock);
    }

    @Test
    void should_give_back_what_it_was_given() {
        // given
        store.put("k", "value", FIVE_MINUTES);

        // when
        Optional<String> found = store.get("k");

        // then
        assertThat(found).contains("value");
    }

    @Test
    void should_find_nothing_under_an_unknown_key() {
        // given
        String unknown = "nobody";

        // when
        Optional<String> found = store.get(unknown);

        // then
        assertThat(found).isEmpty();
    }

    @Test
    void should_keep_an_entry_for_the_whole_window() {
        // given
        store.put("k", "value", FIVE_MINUTES);

        // when
        clock.advance(Duration.ofMinutes(4).plusSeconds(59));

        // then
        assertThat(store.get("k")).contains("value");
    }

    @Test
    void should_keep_an_entry_at_the_exact_expiry_instant() {
        // given
        store.put("k", "value", FIVE_MINUTES);

        // when
        clock.advance(FIVE_MINUTES);

        // then
        assertThat(store.get("k"))
                .describedAs("expiry is strictly after the boundary, not at it")
                .contains("value");
    }

    @Test
    void should_drop_an_entry_once_the_window_has_passed() {
        // given
        store.put("k", "value", FIVE_MINUTES);

        // when
        clock.advance(FIVE_MINUTES.plusSeconds(1));

        // then
        assertThat(store.get("k")).isEmpty();
    }

    @Test
    void should_forget_an_expired_entry_rather_than_hide_it() {
        // given
        store.put("k", "value", FIVE_MINUTES);
        clock.advance(Duration.ofHours(1));

        // when
        store.get("k");
        clock.advance(Duration.ofHours(-2));

        // then
        assertThat(store.get("k"))
                .describedAs("expiry is a deletion, not a filter")
                .isEmpty();
    }

    @Test
    void should_restart_the_window_on_a_second_write() {
        // given
        store.put("k", "first", FIVE_MINUTES);
        clock.advance(Duration.ofMinutes(4));

        // when
        store.put("k", "second", FIVE_MINUTES);
        clock.advance(Duration.ofMinutes(4));

        // then
        assertThat(store.get("k")).contains("second");
    }

    @Test
    void should_remove_an_entry_on_demand() {
        // given
        store.put("k", "value", FIVE_MINUTES);

        // when
        store.remove("k");

        // then
        assertThat(store.get("k")).isEmpty();
    }

    @Test
    void should_not_complain_about_removing_what_is_not_there() {
        // given
        String neverStored = "never-stored";

        // when
        store.remove(neverStored);

        // then
        assertThat(store.get(neverStored)).isEmpty();
    }

    @Test
    void should_keep_keys_apart() {
        // given
        store.put("a", "first", FIVE_MINUTES);
        store.put("b", "second", Duration.ofMinutes(1));

        // when
        clock.advance(Duration.ofMinutes(2));

        // then
        assertThat(store.get("a")).contains("first");
        assertThat(store.get("b")).isEmpty();
    }

    @Test
    void should_refuse_a_ttl_that_expires_on_arrival() {
        // given
        Duration zero = Duration.ZERO;
        Duration negative = Duration.ofMinutes(-1);

        // when
        Throwable fromZero = catchThrowable(() -> store.put("k", "value", zero));
        Throwable fromNegative = catchThrowable(() -> store.put("k", "value", negative));

        // then
        assertThat(fromZero)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("strictly positive");
        assertThat(fromNegative).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_refuse_to_store_nothing() {
        // given
        String nothing = null;

        // when
        Throwable thrown = catchThrowable(() -> store.put("k", nothing, FIVE_MINUTES));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }
}
