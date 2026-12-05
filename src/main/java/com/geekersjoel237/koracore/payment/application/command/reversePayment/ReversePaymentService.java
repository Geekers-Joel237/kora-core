package com.geekersjoel237.koracore.payment.application.command.reversePayment;

import com.geekersjoel237.koracore.payment.ports.in.ReversePaymentCommandHandler;
import com.geekersjoel237.koracore.payment.domain.enums.PaymentMethod;
import com.geekersjoel237.koracore.payment.domain.enums.TriggerSource;
import com.geekersjoel237.koracore.payment.domain.exception.AccountNotFoundException;
import com.geekersjoel237.koracore.payment.domain.exception.InvalidStateTransitionException;
import com.geekersjoel237.koracore.payment.domain.exception.PaymentTimeoutProviderException;
import com.geekersjoel237.koracore.payment.domain.model.Account;
import com.geekersjoel237.koracore.payment.domain.model.AuthorizationRecord;
import com.geekersjoel237.koracore.payment.domain.model.Transaction;
import com.geekersjoel237.koracore.payment.domain.model.TrxStateHistoric;
import com.geekersjoel237.koracore.payment.domain.model.state.TransactionState;
import com.geekersjoel237.koracore.payment.domain.vo.ReverseResult;
import com.geekersjoel237.koracore.payment.ports.out.repository.AccountRepository;
import com.geekersjoel237.koracore.payment.ports.out.repository.AuthorizationRecordRepository;
import com.geekersjoel237.koracore.payment.ports.out.repository.FundsHoldRepository;
import com.geekersjoel237.koracore.payment.ports.out.repository.LedgerRepository;
import com.geekersjoel237.koracore.payment.ports.out.provider.PaymentProviderPort;
import com.geekersjoel237.koracore.payment.ports.out.repository.TransactionRepository;
import com.geekersjoel237.koracore.payment.ports.out.repository.TrxHistoricStatesRepository;
import com.geekersjoel237.koracore.shared.ports.out.transaction.TransactionBoundary;
import com.geekersjoel237.koracore.shared.application.transaction.RetryPolicy;
import com.geekersjoel237.koracore.shared.domain.vo.Amount;
import com.geekersjoel237.koracore.shared.domain.vo.Id;


public final class ReversePaymentService implements ReversePaymentCommandHandler {

    private final TransactionBoundary boundary;
    private final RetryPolicy retry;
    private final AccountRepository accountRepository;
    private final TransactionRepository transactionRepository;
    private final TrxHistoricStatesRepository trxHistoricStatesRepository;
    private final PaymentProviderPort provider;
    private final LedgerRepository ledgerRepository;
    private final AuthorizationRecordRepository authorizationRecordRepository;
    private final FundsHoldRepository holdRepository;

    public ReversePaymentService(TransactionBoundary boundary, RetryPolicy retry,
                                 AccountRepository accountRepository, TransactionRepository transactionRepository,
                                 TrxHistoricStatesRepository trxHistoricStatesRepository, PaymentProviderPort provider,
                                 LedgerRepository ledgerRepository,
                                 AuthorizationRecordRepository authorizationRecordRepository,
                                 FundsHoldRepository holdRepository) {
        this.boundary = boundary;
        this.retry = retry;
        this.accountRepository = accountRepository;
        this.transactionRepository = transactionRepository;
        this.trxHistoricStatesRepository = trxHistoricStatesRepository;
        this.provider = provider;
        this.ledgerRepository = ledgerRepository;
        this.authorizationRecordRepository = authorizationRecordRepository;
        this.holdRepository = holdRepository;
    }

    private static boolean isPosted(TransactionState state) {
        return state == TransactionState.CAPTURED
                || state == TransactionState.SETTLEMENT_PENDING
                || state == TransactionState.SETTLED
                || state == TransactionState.COMPLETED;
    }

    @Override
    public ReversePaymentResult execute(ReversePaymentCommand cmd) {
        if (cmd.reason() == null || cmd.reason().isBlank())
            throw new IllegalArgumentException("Reason is required for reversal");

        Plan plan = boundary.execute(() -> classify(cmd));

        if (plan.holdToRelease() == null)
            return retry.execute(() -> boundary.execute(() -> compensate(cmd)));

        ReverseResult release;
        try {
            release = provider.reverse(plan.paymentMethod(), plan.holdToRelease(), plan.amount(), cmd.correlationId());
        } catch (PaymentTimeoutProviderException e) {
            return retry.execute(() -> boundary.execute(() -> recordReversalUnknown(cmd)));
        }
        return retry.execute(() -> boundary.execute(() -> recordRelease(cmd, release.reversalReference())));
    }

    private Plan classify(ReversePaymentCommand cmd) {
        Transaction tx = reload(cmd.transactionId());
        TransactionState state = tx.snapshot().state();

        if (state == TransactionState.AUTHORIZED) {
            AuthorizationRecord record = findActiveAuthorization(cmd.transactionId());
            return new Plan(record.snapshot().providerReference(), tx.snapshot().amount(), tx.snapshot().paymentMethod());
        }
        if (isPosted(state))
            return new Plan(null, tx.snapshot().amount(), tx.snapshot().paymentMethod());

        throw new InvalidStateTransitionException(state, TransactionState.REVERSED);
    }

    private ReversePaymentResult recordRelease(ReversePaymentCommand cmd, String reversalReference) {
        Transaction tx = reload(cmd.transactionId());

        AuthorizationRecord record = findActiveAuthorization(cmd.transactionId());
        record.cancel();
        authorizationRecordRepository.save(record);
        holdRepository.findActiveByTransactionId(cmd.transactionId()).ifPresent(hold -> {
            ledgerRepository.findFirst().release(hold, lockedAccount(tx.snapshot().fromAccountId()));
            holdRepository.save(hold);
        });

        tx.reverse();
        recordTransition(cmd, tx, TransactionState.AUTHORIZED, reversalReference);
        transactionRepository.save(tx);
        return ReversePaymentResult.of(tx);
    }

    private ReversePaymentResult recordReversalUnknown(ReversePaymentCommand cmd) {
        Transaction tx = reload(cmd.transactionId());
        TransactionState from = tx.snapshot().state();
        tx.markUnknown();
        recordTransition(cmd, tx, from, null);
        transactionRepository.save(tx);
        return ReversePaymentResult.of(tx);
    }

    private ReversePaymentResult compensate(ReversePaymentCommand cmd) {
        Transaction tx = reload(cmd.transactionId());
        TransactionState state = tx.snapshot().state();
        if (!isPosted(state))
            throw new InvalidStateTransitionException(state, TransactionState.REVERSED);

        Account destination = lockedAccount(tx.snapshot().toAccountId());
        Account source = account(tx.snapshot().fromAccountId());

        ledgerRepository.findFirst().reverse(tx, source, destination);
        accountRepository.save(source);
        accountRepository.save(destination);

        tx.reverse();
        recordTransition(cmd, tx, state, null);
        transactionRepository.save(tx);
        return ReversePaymentResult.of(tx);
    }

    private Transaction reload(Id transactionId) {
        return transactionRepository.findById(transactionId)
                .orElseThrow(() -> new AccountNotFoundException(
                        "Transaction not found: " + transactionId.value()));
    }

    private AuthorizationRecord findActiveAuthorization(Id transactionId) {
        return authorizationRecordRepository.findActiveByTransactionId(transactionId)
                .orElseThrow(() -> new IllegalStateException(
                        "No active authorization for transaction: " + transactionId.value()));
    }

    private Account account(Id accountId) {
        return accountRepository.findById(accountId)
                .orElseThrow();
    }

    private void recordTransition(ReversePaymentCommand cmd, Transaction tx, TransactionState from, String providerRef) {
        trxHistoricStatesRepository.save(TrxStateHistoric.of(
                tx.snapshot().transactionId(), from, tx.snapshot().state(),
                TriggerSource.OPERATOR_ACTION, cmd.correlationId(), providerRef,
                cmd.actorId(), cmd.reason()));
    }

    private Account lockedAccount(Id accountId) {
        return accountRepository.findByIdForUpdate(accountId)
                .orElseThrow();
    }

    private record Plan(String holdToRelease, Amount amount, PaymentMethod paymentMethod) {
    }
}
