package com.geekersjoel237.koracore.payment.unit.domain.authorization;

import com.geekersjoel237.koracore.payment.domain.model.AuthorizationRecord;
import com.geekersjoel237.koracore.payment.domain.model.AuthorizationRecord.AuthorizationStatus;
import com.geekersjoel237.koracore.shared.domain.vo.Amount;
import com.geekersjoel237.koracore.shared.domain.vo.Id;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class AuthorizationRecordTest {

    private static final Id TX_ID = new Id("tx-001");
    private static final String PROVIDER_REF = "provider-ref-abc";
    private static final Amount AMOUNT = Amount.of(BigDecimal.valueOf(10_000), "XAF");
    private static final Duration TTL_15_MIN = Duration.ofMinutes(15);

    private AuthorizationRecord freshRecord() {
        return AuthorizationRecord.create(TX_ID, PROVIDER_REF, AMOUNT, TTL_15_MIN);
    }

    private AuthorizationRecord expiredButActive() {
        return AuthorizationRecord.createFromSnapshot(
                new AuthorizationRecord.Snapshot(
                        Id.generate(), TX_ID, PROVIDER_REF, AMOUNT,
                        Instant.now().minus(Duration.ofMinutes(16)),
                        Instant.now().minus(Duration.ofMinutes(1)),
                        AuthorizationStatus.ACTIVE));
    }

    @Test
    void should_be_active_when_created() {
        // given
        Duration ttl = TTL_15_MIN;

        // when
        AuthorizationRecord record = AuthorizationRecord.create(TX_ID, PROVIDER_REF, AMOUNT, ttl);

        // then
        assertThat(record.snapshot().status()).isEqualTo(AuthorizationStatus.ACTIVE);
    }

    @Test
    void should_expire_at_the_authorization_instant_plus_the_ttl() {
        // given
        Instant before = Instant.now();

        // when
        AuthorizationRecord record = freshRecord();

        // then
        Instant after = Instant.now();
        Instant authorizedAt = record.snapshot().authorizedAt();
        assertThat(authorizedAt).isBetween(before, after);
        assertThat(record.snapshot().expiresAt()).isEqualTo(authorizedAt.plus(TTL_15_MIN));
    }

    @Test
    void should_not_be_expired_within_the_ttl() {
        // given
        AuthorizationRecord record = freshRecord();

        // when
        boolean expired = record.isExpired();

        // then
        assertThat(expired).isFalse();
    }

    @Test
    void should_be_expired_once_the_ttl_has_passed() {
        // given
        AuthorizationRecord record = expiredButActive();

        // when
        boolean expired = record.isExpired();

        // then
        assertThat(expired).isTrue();
    }

    @Test
    void should_be_active_when_active_and_within_the_ttl() {
        // given
        AuthorizationRecord record = freshRecord();

        // when
        boolean active = record.isActive();

        // then
        assertThat(active).isTrue();
    }

    @Test
    void should_not_be_active_when_expired_though_its_status_is_still_active() {
        // given
        AuthorizationRecord record = expiredButActive();

        // when
        boolean active = record.isActive();

        // then
        assertThat(active).isFalse();
    }

    @Test
    void should_not_be_active_once_consumed() {
        // given
        AuthorizationRecord record = freshRecord();

        // when
        record.consume();

        // then
        assertThat(record.isActive()).isFalse();
    }

    @Test
    void should_not_be_active_once_cancelled() {
        // given
        AuthorizationRecord record = freshRecord();

        // when
        record.cancel();

        // then
        assertThat(record.isActive()).isFalse();
    }

    @Test
    void should_record_consumed_when_consumed() {
        // given
        AuthorizationRecord record = freshRecord();

        // when
        record.consume();

        // then
        assertThat(record.snapshot().status()).isEqualTo(AuthorizationStatus.CONSUMED);
        assertThat(record.isActive()).isFalse();
    }

    @Test
    void should_record_cancelled_when_cancelled() {
        // given
        AuthorizationRecord record = freshRecord();

        // when
        record.cancel();

        // then
        assertThat(record.snapshot().status()).isEqualTo(AuthorizationStatus.CANCELLED);
        assertThat(record.isActive()).isFalse();
    }

    @Test
    void should_record_expired_when_expired() {
        // given
        AuthorizationRecord record = freshRecord();

        // when
        record.expire();

        // then
        assertThat(record.snapshot().status()).isEqualTo(AuthorizationStatus.EXPIRED);
        assertThat(record.isActive()).isFalse();
    }

    @Test
    void should_carry_every_field_in_its_snapshot() {
        // given
        AuthorizationRecord record = freshRecord();

        // when
        AuthorizationRecord.Snapshot snap = record.snapshot();

        // then
        assertThat(snap.id()).isNotNull();
        assertThat(snap.transactionId()).isEqualTo(TX_ID);
        assertThat(snap.providerReference()).isEqualTo(PROVIDER_REF);
        assertThat(snap.authorizedAmount()).isEqualTo(AMOUNT);
        assertThat(snap.authorizedAt()).isNotNull();
        assertThat(snap.expiresAt()).isNotNull();
        assertThat(snap.status()).isEqualTo(AuthorizationStatus.ACTIVE);
    }
}
