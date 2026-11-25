package com.geekersjoel237.koracore.payment.unit.domain.ledger;

import com.geekersjoel237.koracore.payment.domain.model.LedgerEntry;
import com.geekersjoel237.koracore.payment.domain.enums.LedgerEntryType;
import com.geekersjoel237.koracore.shared.domain.vo.Amount;
import com.geekersjoel237.koracore.shared.domain.vo.Id;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class LedgerEntryTest {

    private static final Id OP_ID = new Id("op-001");
    private static final Id ACC_ID = new Id("acc-001");
    private static final Amount AMT = Amount.of(BigDecimal.valueOf(100), "XAF");

    @Test
    void should_create_debit_operation_when_valid_params() {
        // given
        LedgerEntryType debit = LedgerEntryType.DEBIT;

        // when
        LedgerEntry entry = LedgerEntry.create(OP_ID, debit, AMT, ACC_ID);

        // then
        assertThat(entry.snapshot().type()).isEqualTo(LedgerEntryType.DEBIT);
    }

    @Test
    void should_create_credit_operation_when_valid_params() {
        // given
        Amount creditAmt = Amount.of(BigDecimal.valueOf(50), "XAF");

        // when
        LedgerEntry entry = LedgerEntry.create(OP_ID, LedgerEntryType.CREDIT, creditAmt, ACC_ID);

        // then
        assertThat(entry.snapshot().amount()).isEqualTo(creditAmt);
    }

    @Test
    void should_set_created_at_on_creation() {
        // given
        LedgerEntryType debit = LedgerEntryType.DEBIT;

        // when
        LedgerEntry entry = LedgerEntry.create(OP_ID, debit, AMT, ACC_ID);

        // then
        assertThat(entry.snapshot().createdAt()).isNotNull();
    }

    @Test
    void should_store_account_id_correctly() {
        // given
        Id account = ACC_ID;

        // when
        LedgerEntry entry = LedgerEntry.create(OP_ID, LedgerEntryType.DEBIT, AMT, account);

        // then
        assertThat(entry.snapshot().accountId()).isEqualTo(ACC_ID);
    }

    @Test
    void should_throw_when_operation_id_is_null() {
        // given
        Id noId = null;

        // when
        Throwable thrown = catchThrowable(() -> LedgerEntry.create(noId, LedgerEntryType.DEBIT, AMT, ACC_ID));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_throw_when_type_is_null() {
        // given
        LedgerEntryType noType = null;

        // when
        Throwable thrown = catchThrowable(() -> LedgerEntry.create(OP_ID, noType, AMT, ACC_ID));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_throw_when_amount_is_null() {
        // given
        Amount noAmount = null;

        // when
        Throwable thrown = catchThrowable(() -> LedgerEntry.create(OP_ID, LedgerEntryType.DEBIT, noAmount, ACC_ID));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_throw_when_account_id_is_null() {
        // given
        Id noAccount = null;

        // when
        Throwable thrown = catchThrowable(() -> LedgerEntry.create(OP_ID, LedgerEntryType.DEBIT, AMT, noAccount));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }
}
