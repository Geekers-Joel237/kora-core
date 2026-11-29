# KORA Core — sequence diagrams

How a request crosses KORA Core today: the web edge, the command bus, the use cases, the
domain, the ports and the adapters behind them. Every arrow names a class or a method that
exists in `src/main`; when the code changes, these diagrams change with it.

The operator reversal, `POST /admin/payments/{txId}/reverse`, is closed since 2026-11-25 and
is not drawn: `ReversePaymentService` still exists, but no route reaches it.

## Contents

1. [The road of a command](#1-the-road-of-a-command)
2. [Cash-out](#2-cash-out)
3. [Cash-in](#3-cash-in)
4. [P2P transfer](#4-p2p-transfer)
5. [Reads: balance and history](#5-reads-balance-and-history)
6. [Authentication](#6-authentication)
7. [Authorization expiry job](#7-authorization-expiry-job)
8. [Reading the diagrams](#8-reading-the-diagrams)

---

## 1. The road of a command

Every `POST` that moves money or changes a session takes this road. The use case at the
end is the only part that differs; sections 2 to 7 start where this one stops.

```mermaid
sequenceDiagram
    autonumber
    actor Client as Mobile client
    participant CIF as CorrelationIdFilter
    participant JWT as JwtAuthenticationFilter
    participant SEC as Spring Security authorization
    participant ACT as XxxAction
    participant MAP as XxxRequestMapper
    participant BUS as RegisteredCommandBus
    participant CMW as CorrelationIdMiddleware
    participant VMW as ValidationMiddleware
    participant RMW as AntiReplayMiddleware
    participant REG as CommandRegistry
    participant UC as XxxService
    participant EH as ExceptionHandler

    Client->>CIF: POST /payments/cash-out (Bearer, X-Correlation-Id optional)
    Note over CIF: keeps the header, or generates one for a POST<br/>sets the response header, the request attribute and the MDC
    CIF->>JWT: request wrapped with its correlation id
    Note over CIF,SEC: the JWT filter runs inside the Spring Security filter chain,<br/>before its authorization check: /payments/** needs ROLE_CUSTOMER
    JWT->>JWT: JwtTokenIssuer.authenticate(access token)
    Note over JWT: valid: request attribute customerId and ROLE_CUSTOMER<br/>invalid: security context cleared
    JWT->>SEC: authorizeHttpRequests
    alt no or invalid token, or wrong role
        SEC->>EH: HandlerExceptionResolver
        EH-->>Client: 401 UNAUTHENTICATED or 403 FORBIDDEN problem
    end
    SEC->>ACT: @Valid request body, @RequestAttribute customerId
    alt bean validation fails
        ACT->>EH: MethodArgumentNotValidException
        EH-->>Client: 400 VALIDATION_FAILED problem
    end
    ACT->>MAP: toCommand(request, customerId, correlationId)
    MAP-->>ACT: XxxCommand with Id, Pin, Amount, PaymentMethod
    ACT->>BUS: dispatch(command)
    BUS->>CMW: around(command)
    Note over CMW: MDC already set by the filter for HTTP<br/>sets it only for a command from elsewhere
    CMW->>VMW: next
    VMW->>VMW: correlation id present, jakarta constraints on the command
    VMW->>RMW: next
    RMW->>RMW: correlation id seen in the last 5 minutes?
    alt replayed
        RMW->>EH: CommandReplayedException
        EH-->>Client: 409 COMMAND_REPLAYED problem
    end
    RMW->>REG: dispatch(command)
    REG->>UC: execute(command) through its XxxCommandHandler port
    alt the domain refuses
        UC->>EH: BusinessException, code()
        EH-->>Client: 4xx problem, type, code and correlationId
    end
    UC-->>ACT: XxxResult
    ACT-->>Client: 200 XxxResponse.from(result), X-Correlation-Id
```

A problem body always carries the correlation id: `ProblemCorrelationAdvice` copies the
request attribute into every `ProblemDetail` the handlers build with `ProblemDetails.of`.
The handlers are `PaymentExceptionHandler`, `AuthExceptionHandler` and
`SharedExceptionHandler`; each asks the exception for its `code()`.

## 2. Cash-out

The most complete flow: a PIN check outside any transaction, TX-1 that reserves the funds,
two provider calls holding no connection, and TX-2 that writes the ledger, retried alone.

```mermaid
sequenceDiagram
    autonumber
    participant UC as CashOutService
    participant PIN as CustomerPinVerifier
    participant TB as SpringTransactionBoundary
    participant CR as JpaCustomerRepository
    participant AR as JpaAccountRepository
    participant LR as JpaLedgerRepository
    participant L as Ledger
    participant TR as JpaTransactionRepository
    participant HR as JpaTrxHistoricStatesRepository
    participant FH as JpaFundsHoldRepository
    participant PP as PaymentProviderRouter
    participant OM as OrangeMoneyProvider
    participant SIM as MobileMoneyPaymentProviderAdapter
    participant AUR as JpaAuthorizationRecordRepository
    participant RP as RetryPolicy

    UC->>PIN: verify(customerId, pin)
    PIN->>CR: findById
    PIN->>PIN: Customer.matchesPin, BCrypt
    Note over PIN: outside every transaction (ADR-004)<br/>wrong PIN: PinValidationException, 401 INVALID_PIN

    rect rgba(59, 130, 246, 0.15)
        Note over UC,FH: TX-1 — about 10 ms
        UC->>TB: execute(initiate)
        TB->>CR: findById, refuse a suspended customer
        TB->>AR: findByCustomerIdForUpdate (wallet, SELECT FOR UPDATE)
        TB->>AR: findFloatByProviderId (no lock, never written)
        TB->>LR: findFirst
        TB->>L: initiate(wallet, float, CASH_OUT, method, amount)
        Note over L: active accounts, positive amount, available covers it<br/>else InsufficientFundsException, 422
        L-->>TB: Transaction INITIALIZED, no ledger entry
        TB->>L: hold(tx, wallet)
        L->>L: wallet.reserve(amount), FundsHold.place
        L-->>TB: FundsHold ACTIVE
        TB->>TR: save(tx)
        TB->>HR: save(history[0], INITIALIZED)
        TB->>FH: save(hold)
        TB-->>UC: transaction id, customer phone, commit
    end

    Note over UC,SIM: provider I/O — about 1 400 ms, no connection held
    UC->>PP: authorize(amount, method, correlationId, DISBURSEMENT, phone)
    PP->>OM: providerOf(ORANGE_MONEY).authorize
    OM->>SIM: authorize, simulated latency
    alt provider refuses
        SIM-->>UC: PaymentProviderException
        UC->>TB: execute(failAuthorization)
        Note over TB: tx AUTHORIZATION_FAILED, Ledger.release(hold, wallet)<br/>hold RELEASED, reserved amount freed
        TB-->>UC: CashOutResult AUTHORIZATION_FAILED
    else provider times out
        SIM-->>UC: PaymentTimeoutProviderException
        UC->>TB: execute(markCashOutUnknown)
        Note over TB: tx UNKNOWN, hold stays ACTIVE until reconciliation
        TB-->>UC: CashOutResult UNKNOWN
    else authorized
        SIM-->>UC: AuthorizationResult(providerReference, expiresAt)
        UC->>PP: capture(method, providerReference, correlationId)
        PP->>OM: capture
        OM->>SIM: capture
        alt capture refused
            SIM-->>UC: PaymentProviderException
            UC->>TB: execute(failCapture)
            Note over TB: AuthorizationRecord created then CANCELLED<br/>tx AUTHORIZED then CAPTURE_FAILED, hold RELEASED
            TB-->>UC: CashOutResult CAPTURE_FAILED
        else capture times out
            SIM-->>UC: PaymentTimeoutProviderException
            UC->>TB: execute(markCashOutUnknown, with the authorization)
            Note over TB: AuthorizationRecord ACTIVE keeps the provider reference<br/>tx AUTHORIZED then UNKNOWN, hold stays ACTIVE
            TB-->>UC: CashOutResult UNKNOWN
        else captured
            SIM-->>UC: CaptureResult
            rect rgba(34, 197, 94, 0.15)
                Note over UC,AUR: TX-2 — about 20 ms, the only phase retried
                UC->>RP: execute(boundary.execute(settle))
                RP->>TB: execute(settle)
                TB->>TR: findById(tx)
                TB->>AR: findByCustomerIdForUpdate (wallet)
                TB->>AR: findFloatByProviderId
                TB->>AUR: save(AuthorizationRecord ACTIVE, TTL 15 min)
                TB->>TB: tx.authorize(), tx.capture()
                TB->>FH: findActiveByTransactionId
                TB->>L: capture(tx, hold, wallet, float)
                Note over L: hold CONSUMED, wallet.debitReserved<br/>float.credit is a no-op, recordDoubleEntry DEBIT and CREDIT
                TB->>FH: save(hold)
                TB->>AR: save(wallet), balance cache updated with the entries
                TB->>AUR: save(record CONSUMED)
                TB->>TB: pendSettlement, settle, markCompleted
                Note over TB: settlement simulated until reconciliation, Step 6
                TB->>HR: save(history[1..]), one row per transition, AUTHORIZED to COMPLETED
                TB->>TR: save(tx), appends the two ledger entries
                alt optimistic or pessimistic lock lost
                    TB-->>RP: ConcurrentUpdateException
                    RP->>TB: replay TX-2, up to 5 attempts, backoff
                    Note over RP: exhausted: RetryExhaustedException, 503
                end
                TB-->>UC: CashOutResult COMPLETED
            end
        end
    end
```

Every result answers 200 with its state: `AUTHORIZATION_FAILED`, `CAPTURE_FAILED`, `UNKNOWN`
and `COMPLETED` are outcomes, not errors.

TX-2 walks the lifecycle one transition at a time — `AUTHORIZED`, `CAPTURED`,
`SETTLEMENT_PENDING`, `SETTLED`, `COMPLETED` — and `Transaction.transitionTo` records each one
as a `TrxStateHistoric` row, so the history shows every step. The three settlement steps are
simulated until reconciliation (roadmap Step 6) drives them. The `state` column of the
transaction row, by contrast, is written twice: `INITIALIZED` by TX-1, then the final state by
TX-2, in the same commit as the history rows.

## 3. Cash-in

The same three phases as a cash-out, with two differences: no funds are held, since money
comes in, and TX-2 posts the entries with `Ledger.post` instead of capturing a hold.

```mermaid
sequenceDiagram
    autonumber
    participant UC as CashInService
    participant PIN as CustomerPinVerifier
    participant TB as SpringTransactionBoundary
    participant AR as JpaAccountRepository
    participant L as Ledger
    participant TR as JpaTransactionRepository
    participant PP as PaymentProviderRouter
    participant AUR as JpaAuthorizationRecordRepository
    participant RP as RetryPolicy

    UC->>PIN: verify(customerId, pin), outside every transaction

    rect rgba(59, 130, 246, 0.15)
        Note over UC,TR: TX-1
        UC->>TB: execute(initiate)
        TB->>AR: findByCustomerId (wallet, no lock, TX-2 locks it)
        TB->>AR: findFloatByProviderId
        TB->>L: initiate(float, wallet, CASH_IN, method, amount)
        Note over L: no funds check on the float, it is unbounded (ADR-001)
        TB->>TR: save(tx INITIALIZED), history[0]
    end

    UC->>PP: authorize(amount, method, correlationId, COLLECTION, phone)
    alt refused or timed out
        PP-->>UC: PaymentProviderException or PaymentTimeoutProviderException
        UC->>TB: execute(failAuthorization or recordAuthorizationUnknown)
        TB-->>UC: CashInResult AUTHORIZATION_FAILED or UNKNOWN
    else authorized
        PP-->>UC: AuthorizationResult
        UC->>PP: capture(method, providerReference, correlationId)
        alt capture refused or timed out
            UC->>TB: execute(failCapture or recordCaptureUnknown)
            TB-->>UC: CashInResult CAPTURE_FAILED or UNKNOWN
        else captured
            rect rgba(34, 197, 94, 0.15)
                Note over UC,RP: TX-2, retried on ConcurrentUpdateException
                UC->>RP: execute(boundary.execute(settle))
                RP->>TB: execute(settle)
                TB->>AR: findByCustomerIdForUpdate (wallet)
                TB->>AUR: save(AuthorizationRecord ACTIVE)
                TB->>L: post(tx, float, wallet)
                Note over L: float.debit no-op, wallet.credit<br/>recordDoubleEntry DEBIT float, CREDIT wallet
                TB->>AR: save(wallet)
                TB->>AUR: save(record CONSUMED)
                TB->>TR: save(tx COMPLETED), history, two entries
                TB-->>UC: CashInResult COMPLETED
            end
        end
    end
```

## 4. P2P transfer

No provider: a transfer never leaves KORA, so it is one transaction, retried whole on a lost
race. Both wallets are locked before anything is written.

```mermaid
sequenceDiagram
    autonumber
    participant UC as TransferService
    participant PIN as CustomerPinVerifier
    participant RP as RetryPolicy
    participant TB as SpringTransactionBoundary
    participant CR as JpaCustomerRepository
    participant AR as JpaAccountRepository
    participant L as Ledger
    participant TR as JpaTransactionRepository
    participant HR as JpaTrxHistoricStatesRepository

    UC->>PIN: verify(customerId, pin), outside every transaction
    UC->>RP: execute(boundary.execute(move))
    RP->>TB: execute(move)
    rect rgba(34, 197, 94, 0.15)
        Note over TB,HR: one transaction
        TB->>CR: findById(payer), refuse a suspended payer
        TB->>AR: findByCustomerIdForUpdate (payer wallet)
        TB->>CR: findByPhoneNumber(recipient)
        Note over CR: unknown recipient: AccountNotFoundException, 404
        TB->>AR: findByCustomerIdForUpdate (payee wallet)
        Note over AR: suspended payee 422, blocked payee wallet 422
        TB->>L: initiate(payer, payee, P2P_TRANSFER, WALLET, amount)
        Note over L: available covers it, else 422<br/>same wallet: SelfTransferException, 422
        TB->>TR: save(tx INITIALIZED)
        TB->>HR: save(history[0])
        TB->>L: post(tx, payer, payee) after tx.authorize()
        Note over L: payer.debit, payee.credit, recordDoubleEntry
        TB->>AR: save(payer), save(payee)
        TB->>TB: capture, pendSettlement, settle, markCompleted
        TB->>HR: save(history[1..])
        TB->>TR: save(tx COMPLETED)
    end
    alt lost race or deadlock
        TB-->>RP: ConcurrentUpdateException
        RP->>TB: replay the whole move, up to 5 attempts
    end
    TB-->>UC: TransferResult COMPLETED
```

No lock order is imposed between two crossing transfers: a deadlock surfaces as
`ConcurrentUpdateException` and is retried.

## 5. Reads: balance and history

A read skips the command bus: no correlation id is generated for a `GET`, nothing is
validated as a command, nothing can be replayed. The action calls its query port directly,
and the query adapters read with plain JDBC, outside any `TransactionBoundary`.

```mermaid
sequenceDiagram
    autonumber
    actor Client as Mobile client
    participant SEC as Security filters
    participant BA as BalanceAction
    participant BS as BalanceService
    participant RA as JdbcReadAccountQueryAdapter
    participant HA as HistoryAction
    participant HQ as HistoryRequest
    participant HS as TransactionHistoryService
    participant RT as JdbcReadTransactionQueryAdapter
    participant DB as PostgreSQL

    Client->>SEC: GET /payments/balance (Bearer)
    SEC->>BA: getBalance(customerId)
    BA->>BS: execute(BalanceQuery)
    BS->>RA: findBalance(customerId)
    RA->>DB: wallet balance, minus the sum of its ACTIVE funds holds
    RA-->>BS: BalanceResult(balance, available)
    Note over BS: no wallet: AccountNotFoundException, 404
    BA-->>Client: 200 BalanceResponse

    Client->>SEC: GET /payments/history?status&kind&from&to&cursor&limit
    SEC->>HA: getHistory(customerId, filters)
    HA->>HQ: toQuery(customerId)
    Note over HQ: parses status, kind, dates, cursor, limit<br/>malformed: 400 INVALID_ARGUMENT naming the field
    HA->>HS: execute(TransactionHistoryQuery)
    HS->>RA: findWalletId(customerId)
    HS->>RT: findPage(walletId, criteria, pagination)
    Note over HS: a status becomes the states behind it<br/>calendar days become a window in Africa/Douala
    RT->>DB: keyset page, limit + 1 rows, most recent first
    RT-->>HS: PageResult of TransactionRow
    HS->>HS: toSummary: kind from the wallet side, signed amount<br/>CustomerStatus, masked counterpart
    HS-->>HA: PageResult of TransactionSummary
    HA-->>Client: 200 items and nextCursor
```

## 6. Authentication

Every auth `POST` takes the road of section 1 with `/auth/**` open to anonymous callers.
Unlike the payment use cases, each one runs inside a single `TransactionBoundary`, PIN check
and mail included.

```mermaid
sequenceDiagram
    autonumber
    actor Client as Mobile client
    participant RS as RegisterService
    participant VS as VerifyOtpService
    participant LS as LoginService
    participant FS as RefreshTokensService
    participant OS as LogoutService
    participant TB as SpringTransactionBoundary
    participant REPO as Jpa repositories
    participant OTP as MailedOtpChallenge
    participant ST as InMemoryExpiringStore
    participant SMTP as SmtpMailAdapter
    participant TI as JwtTokenIssuer
    participant RTS as RefreshTokenStore

    Client->>RS: POST /auth/register
    RS->>TB: execute
    TB->>REPO: existsByEmail, else 409 EMAIL_ALREADY_REGISTERED
    TB->>REPO: save User, Customer with the BCrypt PIN hash, wallet Account
    TB->>OTP: issue(email, REGISTRATION)
    OTP->>ST: put(otp:email, code, 5 min)
    OTP->>SMTP: send(OtpMailTemplate), up to 3 attempts
    Note over OTP,SMTP: synchronous, inside the transaction<br/>delivery failed: MailDeliveryException, everything rolls back
    RS-->>Client: 201 OtpResponse

    Client->>VS: POST /auth/verify-otp (email, code)
    VS->>TB: execute
    TB->>OTP: consume(email, code)
    OTP->>ST: get then remove
    Note over OTP: absent: OTP_EXPIRED, wrong code: INVALID_OTP, 401
    TB->>REPO: findByEmail(customer)
    TB->>TI: issue(user)
    TI->>RTS: INSERT refresh_tokens row (jti, new family)
    VS-->>Client: 200 access token 15 min, refresh token 7 days

    Client->>LS: POST /auth/login (email, PIN)
    LS->>TB: execute
    TB->>REPO: findByEmail
    TB->>TB: CustomerPinVerifier.verify, BCrypt inside the transaction
    TB->>OTP: issue(email, LOGIN), mail as above
    LS-->>Client: 200 OtpResponse, then verify-otp opens the session

    Client->>FS: POST /auth/refresh (refresh token)
    FS->>TI: holderOf(token), signature, typ refresh, jti still live
    FS->>TB: execute
    TB->>REPO: findById(user), requireActive
    TB->>TI: renew(token, user)
    TI->>RTS: consume(jti), one conditional UPDATE sets used_at
    alt already used: a replay
        TI->>RTS: revokeFamilyOfReplayed, REQUIRES_NEW
        Note over RTS: the revocation commits even though the caller rolls back
        FS-->>Client: 401 TOKEN_INVALID, the whole session ended
    else first exchange
        TI->>RTS: INSERT the new refresh token in the same family
        FS-->>Client: 200 new token pair
    end

    Client->>OS: POST /auth/logout (refresh token)
    OS->>TB: execute
    TB->>TI: revoke(token)
    TI->>RTS: revokeFamilyOf(jti)
    OS-->>Client: 204, the access token stays valid until it expires
```

## 7. Authorization expiry job

The only command no HTTP request starts. It goes through the same bus, so the middlewares of
section 1 apply to it too.

```mermaid
sequenceDiagram
    autonumber
    participant JOB as AuthorizationTtlExpiryJob
    participant BUS as RegisteredCommandBus
    participant ES as ExpireAuthorizationsService
    participant TB as SpringTransactionBoundary
    participant AUR as JpaAuthorizationRecordRepository
    participant TR as JpaTransactionRepository
    participant HR as JpaTrxHistoricStatesRepository
    participant FH as JpaFundsHoldRepository
    participant L as Ledger

    loop every 60 s, @Scheduled(fixedDelay)
        JOB->>BUS: dispatch(ExpireAuthorizationsCommand(generated id, now))
        BUS->>ES: execute, after the three middlewares
        ES->>TB: execute, one transaction for the whole run
        TB->>AUR: findExpiredActive(now)
        loop each expired ACTIVE record
            TB->>TR: findById(transaction)
            alt transaction exists and is not AUTHORIZED
                Note over TB: skipped: an UNKNOWN payment keeps its record<br/>reconciliation needs the provider reference
            else transaction is AUTHORIZED
                TB->>AUR: save(record EXPIRED)
                TB->>TR: tx.failAuthorization(), save
                TB->>HR: save(AUTHORIZED to AUTHORIZATION_FAILED, SYSTEM_JOB)
                TB->>FH: findActiveByTransactionId
                TB->>L: release(hold, wallet locked FOR UPDATE)
            else no transaction at all
                TB->>AUR: save(record EXPIRED), nothing else to fail
            end
        end
    end
```

The job reads the `state` column of the transaction row, not its history. Cash-in and
cash-out pass through `AUTHORIZED` inside TX-2, and the history records it, but the row is
written with the state TX-2 ends on: `COMPLETED`, `CAPTURE_FAILED`, or `UNKNOWN` on a capture
timeout. No row is left in `AUTHORIZED` between two transactions, so today the `AUTHORIZED`
branch is reached only by a flow that would commit that state — the closed reversal was
meant to act on one — and a record whose transaction is gone takes the last branch. The
record's role, its gaps and the options studied are in the
[state of view v3, §9.10](../kora-core-state-of-view-v3.md#910-the-authorization-record-and-what-kora-knows-of-a-provider-operation).

## 8. Reading the diagrams

- **TX-1, provider I/O, TX-2** — a tinted box is a transaction opened by
  `SpringTransactionBoundary`, and its first note names it: blue for a transaction run once,
  green for one `RetryPolicy` may replay. The tints are translucent, so the text stays readable
  on a light or a dark page. No provider call sits inside a box (ADR-004).
- **Locks** — `FOR UPDATE` is a pessimistic row lock (`findByCustomerIdForUpdate`,
  `findByIdForUpdate`). The float account is never locked, since its balance is never written.
- **Outcomes and errors** — a provider refusal or timeout is a recorded state answered with
  200. A refusal by the domain is a `BusinessException`, answered as a problem whose `code`
  is documented in [problems.md](../problems.md).
- **Money** — only `Ledger` moves an account, and it writes the entries in the same call:
  `post` and `reverse` for posted money, `hold`, `capture` and `release` for funds set aside
  ([ADR-008](../adr/ADR-008-funds-holds.md)).
