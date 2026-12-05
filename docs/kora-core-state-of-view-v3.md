# Kora Core — What Holds, and What Does Not

## An Engineering State of View, v3

**Author**: Ivan Joël Tchatchoua Bayon — [@Geekers-Joel237](https://github.com/Geekers-Joel237)
**Date**: 2026-11-29 · **Basis**: commit `f0a1292` on `develop`
**Scope**: Steps 0, 1, 3 delivered · Step 2 phase A · Step 4 not started

> v1 (Step 1) and v2 (Steps 3 and 2A) stay as they were written. v3 was first written on
> 2026-10-15 at `d28a6be`, then carried status updates on 2026-10-17 and 2026-11-23; on
> 2026-11-29 it was rewritten into one document that states the system as it is at the basis
> above. Nothing was dropped: every limit keeps its ID, and a closed one keeps its closing date
> and its evidence (§2.2). §9 records how each claim was checked, and what was established by
> reading only.

---

## Contents

0. [Summary](#0-summary)
1. [The system today](#1-the-system-today)
2. [What holds](#2-what-holds)
3. [Decisions and their price](#3-decisions-and-their-price)
4. [Limits still open](#4-limits-still-open)
5. [What Kora knows of a provider operation](#5-what-kora-knows-of-a-provider-operation)
6. [The operator reversal](#6-the-operator-reversal)
7. [What comes next](#7-what-comes-next)
8. [How this document changed](#8-how-this-document-changed)
9. [Method and verification](#9-method-and-verification)

---

## 0. Summary

- **Inside a transaction, the money is safe.** Double entry is verified on every write, the
  ledger is append-only in the database, a debit can never spend funds an in-flight cash-out
  holds, and the application cannot change its own schema (§2).
- **Across the provider call, it is not.** Kora learns of a provider operation only once both
  provider calls have answered, inside TX-2. A provider success followed by a failed TX-2, or a
  crash between TX-1 and TX-2, leaves no usable trace, and nothing would notice (L-2, L-3, §5).
  These gaps are accepted until Steps 4 to 6.
- **Security is a baseline, not yet a posture.** Tokens are hardened and revocable, the
  database role is least-privilege; but there is no rate limiting, OTP attempts are unbounded,
  and the OTP mail is sent inside the transaction with no SMTP timeout (L-8, L-9, N-5).
- **The contract is pinned.** Every error is an RFC 9457 problem with a stable `code` and the
  correlation id, and every customer-facing response is compared to a committed file (§2.3).
- **Observability is still for load tests only.** No business metric, no alert, no trace
  (L-15).
- **Performance is measured once, on a laptop, at 25 req/s.** The Step 3 target is 100 req/s.

The next work is **money safety at the provider boundary**: write what Kora knows of a provider
operation *before* the call (§5, §7). Each authorization already lives as long as its provider
says, since 2026-11-30.

---

## 1. The system today

| Area | State |
|---|---|
| Operations | Register, OTP login, refresh, logout · cash-in, cash-out, P2P transfer, balance, history. The operator reversal is **closed** since 2026-11-25 (§6) |
| API | 10 routes: 5 under `/auth`, 5 under `/payments`. Plus `/test/**`, compiled in every build and active under the `perf` profile only |
| Ledger | Double entry, append-only, per transaction and per currency. One currency in practice (XAF), whole units only at the web edge |
| Lifecycle | 12 states; 9 reached by a live flow. `FAILED` and `SETTLEMENT_FAILED` by none, `REVERSED` only by the closed reversal. Each transition writes a `TrxStateHistoric` row |
| Funds | A cash-out sets its funds aside as a `FundsHold` in TX-1 (ADR-008); every debit is checked against the available balance — ledger balance minus active holds |
| Provider | One provider per payment method — `OrangeMoneyProvider`, `MomoProvider`, `CardProvider` — behind `PaymentProviderRouter`; all three compose the stub `MobileMoneyPaymentProviderAdapter`, which simulates latency, refusals and timeouts. `WALLET` has none |
| Shape | One Gradle project, one deployable. Three packages (`auth`, `payment`, `shared`), each hexagonal; eight classes still cross between `auth` and `payment` |
| Persistence | PostgreSQL 17 (16 in the tests), 8 Flyway migrations, 12 `CHECK` constraints on enumerated columns, an append-only trigger on the ledger, two database roles |
| Tests | 81 classes, 791 test methods; 897 runs in the last full build (2026-11-29), 0 failures, 2 skipped on purpose (L-2). Unit 633 · integration 119 · contract 65 · e2e 80 runs. Every test named `should_…` with `// given`, `// when`, `// then` |
| Coverage | Unit level, hexagon: 99.9 % lines, 99.3 % branches; payment held at 100 %. All suites: 97.3 % lines, 94.4 % branches. Floors enforced on every build |
| Load | ADR-005 amendment, 2026-10-13, local machine, 25 req/s: balance p95 8.7 ms · cash p95 2.06 s · transfer p95 219 ms (target < 200, missed) · 0 % errors. Not re-run since |
| Clients | Mobile app (`mobile/`) consuming the customer contract `api-contract/payments.openapi.json`; it never sees the operator surface |
| Decisions | 9 ADRs; ADR-009 makes `ROADMAP.md` the single roadmap |

How a request crosses these layers is drawn in
[architecture/sequence-diagrams.md](./architecture/sequence-diagrams.md).

---

## 2. What holds

### 2.1 Invariants, and what enforces them

| Invariant | Enforced by | Pinned by |
|---|---|---|
| `SUM(DEBIT) = SUM(CREDIT)` per transaction and currency | `Transaction.verifyDoubleEntry()` after every `recordDoubleEntry()`; a domain rule by decision, no database constraint | `FinancialInvariantsDbTest`, `MoneyIntegrityE2ETest` |
| Ledger entries are append-only; a correction is a compensating pair | Triggers refuse any `UPDATE` or `DELETE` on `ledger_entries` and `trx_state_historics`, a soft delete included; `ck_ledger_entries_amount` refuses a negative amount | `AppendOnlyLedgerDbTest` |
| No debit spends funds an in-flight debit holds | `Account.debit` and `Account.reserve` refuse anything beyond `available()`; the cash-out hold is placed in TX-1 under the wallet lock | `ConcurrentDebitE2ETest` |
| No provider call inside a database transaction | TX-1 · provider I/O · TX-2 in cash-in and cash-out (ADR-004) | Review rule 4 only; no test |
| A retry wraps the transaction, never the reverse | `retry.execute(() -> boundary.execute(...))`, on `ConcurrentUpdateException` only, TX-2 only | `RetryScopeTest` |
| A rollback happens by throwing | `TransactionBoundary` hands out no transaction status | `SpringTransactionBoundaryTest` |
| A provider timeout is not a refusal | `PaymentTimeoutProviderException` moves the transaction to `UNKNOWN`; a cash-out hold stays `ACTIVE` | `PaymentUseCaseTest`, `ProviderFailureE2ETest` |
| An access token and a refresh token are never interchangeable | One signing key per use and a `typ` claim | `JwtTokenIssuerTest`, `AuthE2ETest` |
| A refresh token is exchanged once; a replay ends its session | One conditional `UPDATE`; the family revoked in `REQUIRES_NEW` | `AuthE2ETest` |
| The application cannot change its own schema | It connects as `kora_app`, DML only, no `UPDATE` or `DELETE` on the ledger tables | `ApplicationDatabaseRoleTest` |
| An enumerated column holds only what the domain defines | 12 `CHECK` constraints, asserted equal to the Java values | `EnumColumnConstraintsDbTest` in `auth` and `payment` |
| The hexagon names no framework | The allow-list of `application/` and `ports/` is empty | `HexagonalArchitectureTest`, `ModuleBoundariesTest` |

### 2.2 Limits closed or withdrawn

| ID | Limit | Status | How |
|---|---|---|---|
| L-1 | Cash-out checked funds without a reservation, then paid out | **Closed** 2026-10-17 | Funds holds (ADR-008); reproduced first by `ConcurrentDebitE2ETest` |
| L-5 | `SETTLED` and `COMPLETED` written at capture | **Withdrawn** 2026-10-17 | Settlement is internal; the customer reads `CustomerStatus`, `COMPLETED` from capture on |
| L-6 | Ledger invariants not enforced by the database | **Closed** 2026-10-17, for append-only | `V202610171900__make_ledger_append_only.sql`; the trigger also caught Hibernate re-pointing entries, now read-only. Double entry stays a domain rule |
| L-10 | `/auth/refresh` accepted any validly signed token | **Closed** 2026-10-16 | One key per use, `typ` claim, refresh tokens recorded, exchanged once, revocable by family |
| L-11 | The application connected as the superuser | **Closed** 2026-10-17 | `kora_migration` owns the schema, `kora_app` serves traffic |
| L-12 | `UNKNOWN` was unwired | **Closed** 2026-10-17 | A provider timeout leads into it; since 2026-11-21 the expiry job leaves it alone (E-2) |
| L-13 | A provider failure during a reversal escaped as 500; its answer was ignored | **Closed** 2026-11-25 | 502 on a refusal; `success` left the provider results, a refusal is an exception only; the release records the reversal reference |
| L-14 | The XAF whole-unit rule lives at the web edge only | **Withdrawn** 2026-10-17 | Currency is an open set; XAF is today's usage, not a domain rule |
| N-6 | A 401 or a 403 was not a problem detail | **Closed** 2026-11-24 | The security handlers delegate to the exception handlers |
| N-7 | No error carried a machine-readable code | **Closed** 2026-11-24 | Every refusal declares its `code()`; `type` points to its entry in `docs/problems.md` |
| N-8 | No response carried the correlation id | **Closed** 2026-11-24, for the correlation id | `CorrelationIdFilter` returns it in a header and in every problem; tracing is L-15 |
| N-9 | The correlation id reached no log line | **Closed** 2026-11-24 | `logging.pattern.correlation`; observed in `CorrelationIdLoggingE2ETest` |
| N-10 | A refused transition named its states by their Java object | **Closed** 2026-11-25 | Both states named, nothing internal |
| E-1 | An expired cash-out authorization kept its hold `ACTIVE` | **Closed** 2026-11-21 | The expiry job releases the hold of a payment it fails |
| E-2 | One `UNKNOWN` payment stopped every authorization from expiring | **Closed** 2026-11-21 | The expiry job acts on `AUTHORIZED` payments only |
| H-1 | Dead repository methods | **Removed** 2026-10-17 | — |

### 2.3 The contract

- **Errors.** Every error, security included, is `application/problem+json` (RFC 9457) with a
  `type` URI, a stable `code` catalogued in [problems.md](./problems.md), and the request's
  `correlationId`. A success returns the resource itself, with no envelope. An envelope shared
  by success and error was considered and rejected: it repeats the status and weakens the
  OpenAPI types.
- **Correlation.** `CorrelationIdFilter` keeps the `X-Correlation-Id` a request sent, or gives a
  command one, returns it in the response header and in every problem, and prints it on every
  log line of the request. A read gets none unless it sent one.
- **Pinned.** Every customer-facing response is compared — status, content type, body — to a
  committed file under `src/test/resources/contracts/`, and `api-contract/payments.openapi.json`
  is held to declare exactly the responses those files observe. A boundary changes only
  through a reviewed diff.

---

## 3. Decisions and their price

Each row is a choice made on purpose. "Cost" is the part still being paid.

| # | Decision | Rejected alternative | Why | Cost still paid |
|---|---|---|---|---|
| D-1 | **Balance cache**: `accounts.balance_amount` written in the same transaction as the ledger entries (ADR-001) | Compute the balance from the ledger on every read | Constant-time reads, one row to lock | Two sources of truth, and nothing checks that they agree (L-7) |
| D-2 | **Micro-transactions**: TX-1 · provider I/O · TX-2 (ADR-004) | One `@Transactional` around the flow | It held a connection during the provider call: p95 60 s and 73.93 % errors at 25 req/s | No transaction spans the money movement; what fails between the phases is a gap (L-2, L-3) |
| D-3 | **One endpoint per operation** (ADR-003) | Separate authorize and capture calls exposed to the client | Simpler for the client; the server drives the flow | The client waits the full provider latency, about 2 s, on one request |
| D-4 | **Hexagonal before modular** (ADR-007) | Follow the roadmap order | A module boundary drawn over a framework-coupled layer would freeze that coupling | Step 2 is still open; the 50 000 tx/day gate of Step 3 was never measured |
| D-5 | **`TransactionBoundary` is not a Unit of Work**; a rollback happens only by throwing | A UoW port, or `setRollbackOnly` | Hibernate already tracks writes | A use case cannot commit partial work on purpose. Intentional |
| D-6 | **Retry wraps TX-2 only, on `ConcurrentUpdateException` only** | Retry the whole flow, or inside the transaction | Retrying across the provider charges the customer twice | Any other TX-2 failure is final, even after the provider moved the money (L-2) |
| D-7 | **Settlement is recorded synchronously**: TX-2 walks `CAPTURED → SETTLEMENT_PENDING → SETTLED → COMPLETED`, one history row per transition | Stop at `SETTLEMENT_PENDING` and settle later | Nothing reconciles yet (Step 6) | `SETTLED` states a fact nobody observed; reconciliation will own it |
| D-8 | **Real in-memory doubles, no mocking framework** | Mockito | A double behaves like the real thing and can be asserted | Each double has to be maintained, and kept honest |
| D-9 | **`CHECK` constraints instead of native `ENUM` types** | `CREATE TYPE … AS ENUM` | PostgreSQL has no `DROP VALUE` | A new enum constant needs a migration in the same diff; a test asserts both sides equal |
| D-10 | **PIN checked with BCrypt on every payment**, outside the payment's transactions | Check it once per session, or a cheaper hash | A stolen access token alone cannot move money | About 60–80 ms of CPU per payment; the first expected bottleneck at 100 req/s |
| D-11 | **Stub providers** | A real sandbox | Every failure mode reproducible in a test | Real network behaviour never met: late confirmations, lost webhooks, partial failures |
| D-12 | **Metrics exported to InfluxDB in the `perf` profile only** | Always-on metrics | No metrics stack running for a few hours of load tests a month | Every other profile, `prod` included, has no metric (L-15) |
| D-13 | **Funds holds instead of an early debit** (ADR-008) | Debit in TX-1 and compensate on failure | No ledger entry for money that never moved | A hold left `ACTIVE` by a crash blocks the funds until resolved by hand (L-3) |
| D-14 | **A contract level with golden files** | Assert a few fields per response | Any change to the boundary shows as a diff | Every intended change to a response rewrites a committed file |
| D-15 | **Problem details with a stable `code`** | A success-and-error envelope | The status keeps its meaning, the OpenAPI types stay strict | Every refusal declares its code, and its entry in `problems.md` is required |
| D-16 | **The operator reversal closed until its journey is refined** (2026-11-25) | Keep it open and fix it point by point | Three operations under one name, and ADR-002 departs from the code on two (§6) | No operator can correct a payment through the API |
| D-17 | **One two-phase contract for every provider** — `authorize`, then `capture` — each provider giving its phases their meaning (§5.5) | A path per payment method in the use cases | Any provider plugs in without touching the use cases | A mobile-money `authorize` may be a mere availability check, or nothing |

---

## 4. Limits still open

Ranked by impact. Each entry gives where it is, what fails, its status and where it is meant
to close. "By reading" means no test reproduces it yet.

### 4.1 Money

**L-2 · A provider success followed by a TX-2 failure leaves no usable trace.** The
`AuthorizationRecord` that ADR-004 counted on is created inside TX-2, so it rolls back with it;
the only trace left is the `INITIALIZED` row of TX-1, without the provider's reference. A cash-in
ends with its wallet not credited, a cash-out with its hold `ACTIVE`. The same follows when the
retry runs out (503). Reproduced by `ProviderSuccessLostE2ETest`, kept `@Disabled` to document it.
**Accepted** until reconciliation (Step 6) catches it as `MISSING_INTERNAL`; the durable trace of
§5 option D closes it earlier.

**L-3 · A crash between TX-1 and TX-2 leaves the transaction `INITIALIZED` for good**, and a
cash-out's hold `ACTIVE`: the customer's funds stay blocked. No reaper, no detection query.
**Accepted** until the cash-out saga of Step 5; reconciliation is the safety net.

**L-4 · No idempotency.** A client retry creates a second transaction. The anti-replay
middleware is not a substitute: it is keyed on a correlation id the server generates when the
client sends none, it records the id before the command runs, it is not bound to the user, it
answers 409 instead of the original result, and it lives in the JVM heap. **Accepted** until
Step 4.

**L-7 · Nothing checks the balance cache against the ledger** (D-1). On divergence the ledger
wins, but nothing computes the divergence, and the float account's position is visible only
through `ledger_entries`. **Deferred**: a scheduled, detection-only query comes with the balance
snapshots of Step 6.

**N-11 · The `AuthorizationRecord` does almost none of what it was designed for.** No committed
transaction is ever `AUTHORIZED`, so the expiry job is dormant; it does not cover L-2.
**Accepted** 2026-11-29, option A. Its lifetime comes from the provider since 2026-11-30.
Studied in §5.

### 4.2 Security

**L-8 · OTP attempts are unbounded.** `MailedOtpChallenge.consume` counts no attempt; a wrong
code leaves the challenge alive for its 5 minutes. **Open**, Step 4.

**L-9 · No rate limiting**, on `/auth/**`, on PIN checks or on payments: no dependency, no
filter. **Open**, Step 4.

**N-5 · The OTP mail is sent inside the transaction, with no bound on the wait.**
`RegisterService` and `LoginService` call `otpChallenge.issue` within `boundary.execute`, so the
SMTP exchange holds a database connection. No profile sets an SMTP connection or read timeout,
and `MailedOtpChallenge` tries three times: a mail server that stops answering exhausts the pool
through `/auth/register` and `/auth/login`, as ADR-004 saw for the provider. The code is put in
the expiring store, which is not transactional, before the commit; and a crash between the send
and the commit loses the outcome. **Open**, by reading. SMTP timeouts first; asynchronous
delivery after commit through the outbox in Step 5.

**N-3 · `refresh_tokens` is never purged.** Every login and every refresh adds a row; the only
scheduled job is the authorization expiry. **Open**.

Accepted with L-10: an access token stays valid up to 15 minutes after logout, and two
concurrent refreshes with the same token count as a replay.

Lower: the `/test/**` endpoints are compiled into every build and enabled by the `perf` profile
alone; one of them returns OTP codes.

### 4.3 Correctness

**N-4 · An unhandled server error reaches the client as 401.** `/error` is not permitted in
`SecurityConfig`, so an exception without a handler — an `IllegalStateException` among them —
dispatches to `/error` and falls under `anyRequest().authenticated()`. A server fault looks like
an expired session, and the mobile client refreshes or logs out. Seen in the logs while
reproducing L-2. **Open**, by reading.

**N-12 · `ConcurrentDebitE2ETest` fails intermittently in the full suite.** Its three tests — the
end-to-end proof of L-1 — failed together in 2 of 7 local `clean` builds on 2026-12-05, and passed
4 times out of 4 run alone. All three falling at once points at their Spring context or their
setup rather than at a race between debits; the machine was short of memory at the time, which
would hit their 5 s `await` and the 500 ms simulated provider latency first. The failure message
was not captured: the reproduction loop was stopped for lack of memory. **Open**, not
reproduced. Never retried until green: the CI's test summary shows the message on the next
failure, and a cold local reproduction is to run.

Lower: `UserStatus.PENDING` is never assigned; no flow leads to `FAILED` or `SETTLEMENT_FAILED`, and `REVERSED` is reached only by the closed reversal. `SETTLEMENT_FAILED` waits for reconciliation; `FAILED` has no caller in `src/main`.

### 4.4 Performance and scale

- **No measurement above 25 req/s**, and the only one comes from a laptop. The 100 req/s run is
  calibrated, not executed.
- **One Tomcat thread blocked per provider call**, about 1.9 s: roughly 95 busy threads at
  100 req/s, out of 200. Virtual threads are off. No timeout and no circuit breaker on the
  provider; a slow real provider would exhaust the threads before the connection pool.
- **CPU bound by BCrypt** before the database (D-10).
- **One instance by construction**: the OTP store and the anti-replay window live in the JVM
  heap.

### 4.5 Architecture

- **Step 2 is phase A only.** Eight classes cross between `auth` and `payment`, recorded as an
  equality in `ModuleBoundariesTest`; closing them needs a published `OpenWalletUseCase` and a
  wallet lookup by phone number.
- **Documentation drift.** `ROADMAP.md` (Step 2) still counts eleven crossing classes and
  places `PhoneNumber` in `auth`; the truth is eight, and `PhoneNumber` is in the kernel.
  ADR-004 dates its gap fixes to "Step 3", and ADR-006 points to a section of `CONTRIBUTING.md`
  that now lives in `docs/development/local-setup.md`; ADRs are records and stay as written.

### 4.6 Observability

**L-15 · Production would be blind.** Metrics reach InfluxDB in the `perf` profile only. There
is no business metric, no alert, and no tracing library: a request carries a correlation id,
not a trace id. **None of L-2, L-3 or L-7 would be noticed today.** **Open**; the first step is
a trace id on every request (§7).

---

## 5. What Kora knows of a provider operation

*Established 2026-11-29 by reading `CashInService`, `CashOutService`,
`ExpireAuthorizationsService`, `ReversePaymentService`, `MobileMoneyPaymentProviderAdapter` and
ADR-002, ADR-004 and ADR-008, and by drawing every flow; not reproduced by a new test.*

### 5.1 The problem to solve

The `AuthorizationRecord` is a symptom. The question underneath is: *what does Kora know of an
operation at the provider, and from when?* Today it learns of one only once both provider calls
have answered, inside TX-2. Four holes follow:

| | Hole | Today |
|---|---|---|
| **L-2** | The provider moved the money, then TX-2 fails | No internal trace: the provider reference is lost with the rollback |
| **G-1** (ADR-004) | A crash between TX-1 and TX-2 | The transaction stays `INITIALIZED` and a cash-out's hold `ACTIVE`, for good (L-3) |
| **UNKNOWN** | A provider timeout | The transaction waits for a reconciliation that does not exist yet (Step 6) |
| **TTL** | An authorization that expires | The expiry job is never given anything to act on |

### 5.2 What the record was meant to be

ADR-002, section `AUTHORIZED`: Kora's trace of an authorization granted by the provider — its
`providerReference`, needed to capture, cancel or reconcile; the authorized amount; and a
lifetime past which the provider invalidates the authorization. ADR-002 also gave it the
reservation of the funds; since ADR-008 that belongs to `FundsHold`. The two now live apart:

| Object | What it says | States | What ends it |
|---|---|---|---|
| `AuthorizationRecord` | the provider authorized this, under this reference | `ACTIVE` → `CONSUMED` · `CANCELLED` · `EXPIRED` | it is closed, never released |
| `FundsHold` | these wallet funds are set aside | `ACTIVE` → `CONSUMED` · `RELEASED` | `Ledger.release`, which gives the available balance back |

### 5.3 Where it is created and closed

Always after the provider answered, never in TX-1:

| Path | Created | Closed | Real lifetime |
|---|---|---|---|
| Success — `settle`, TX-2 | `ACTIVE` | `consume()`, same transaction | none: an audit row |
| Capture refused — `failCapture` | `ACTIVE` | `cancel()`, same transaction | none: an audit row |
| Capture timed out — `recordCaptureUnknown` (cash-in), `markCashOutUnknown` (cash-out) | `ACTIVE` | never | **the only real one**: it keeps the provider reference for reconciliation, and the expiry job skips it because the transaction is `UNKNOWN` |
| Authorization refused or timed out | — | — | the provider authorized nothing, so there is nothing to record |
| Reversal of an `AUTHORIZED` payment | — | `cancel()` | endpoint closed since 2026-11-25 |
| Expiry job | — | `expire()` | only for a transaction whose `state` is `AUTHORIZED`, or one that no longer exists |

### 5.4 What falls short

- **The TTL protects nothing.** The expiry job reads the `state` column of the transaction row,
  not its history. TX-2 walks the lifecycle one transition at a time and records each, so the
  history does show `AUTHORIZED` and `CAPTURED`; but the row is written with the state TX-2 ends
  on — `COMPLETED`, `CAPTURE_FAILED` or `UNKNOWN`. No row waits in `AUTHORIZED` between two
  transactions, so no active record is ever attached to one. The job is correct and tested in
  `PaymentUseCaseTest.AuthorizationExpiry`, but those tests build their `AUTHORIZED` transaction
  by hand; no use case produces that case today.
- **The TTL was Kora's, not the provider's.** **Closed** 2026-11-30. Every record got a
  hard-coded `AUTHORIZATION_TTL` of 15 minutes, whatever the provider's `expiresAt`. Now
  `CashInService` and `CashOutService` give the record the provider's `expiresAt`, and each
  provider authorizes for its own window, `kora.provider.<provider>.authorization-window`:
  `orange-money`, `momo`, `card`, 15 minutes by default. Evidence:
  `PaymentMethodProviderWindowTest`, and two cases of `PaymentUseCaseTest.ProviderTimeoutTests`,
  one per use case.
- **It does not cover L-2.** Created inside TX-2, it rolls back with TX-2, so the provider
  reference is lost exactly when it is needed.

### 5.5 One provider contract, whatever the provider

Kora is built so that any provider can be plugged in behind `PaymentProviderPort`, with no
provider-specific path in the use cases. Every provider therefore implements the same two-phase
structure, the card model, and decides what each phase means for it:

| Phase | What it guarantees to Kora | A card provider | A mobile-money operator |
|---|---|---|---|
| `authorize` | the operation may proceed, under this reference, until `expiresAt` | the card authorization, with the network's hold on the funds | a quick availability check of the operator, nothing at all, or the collection request itself |
| `capture` | the operation is done at the provider | the capture of the authorized amount | the collection itself when `authorize` was only a check; when `authorize` already collected, a direct query of the transaction's status at the operator, without waiting for a webhook that may never come |

- **The authorization window comes from the provider.** Each provider carries its own
  configuration and returns its window in `AuthorizationResult.expiresAt`; Kora reads it, and
  never assumes one of its own. A provider with no window to speak of returns one that covers
  its capture.
- **The use cases do not change with the provider.** TX-1, `authorize`, `capture`, TX-2, the
  funds hold, the timeouts and `UNKNOWN` keep the same meaning for every method.
- **The status query is the reliable path.** A webhook is an optimisation, not the source of
  truth: `capture` asks the provider directly, so a lost callback leaves no payment undecided.

### 5.6 The options studied

| | Option | What it solves | What it costs | Verdict |
|---|---|---|---|---|
| **A** | Keep the code; the record is an audit row, the expiry job dormant | Nothing; every hole stays listed and accepted until Steps 4 to 6 | A tested job for a case no flow produces | **Chosen 2026-11-29**, as a transitional state |
| **B** | Remove the TTL and the expiry job | Dead code and a false promise | The job comes back as soon as a state `AUTHORIZED` is committed — a provider whose capture comes later | **Rejected**: every provider keeps the two-phase structure of §5.5 |
| **C** | Commit the authorization as soon as it arrives: a small transaction after `authorize` moves the transaction to `AUTHORIZED` and saves the record `ACTIVE`, then capture, then TX-2 | The TTL and the job regain their meaning; the provider reference survives a failed capture or TX-2 | One more transaction per payment; `AUTHORIZED` visible to the customer as `PENDING`; a new crash window between authorization and capture | **Rejected on its own.** If the capture succeeds and TX-2 then fails — L-2 — the transaction stays `AUTHORIZED` with an active record; at the end of the TTL the expiry job fails the payment and **releases the hold**. On a cash-out the provider has paid the customer and Kora gives the funds back as well: a double spend. Safe only once the job asks the provider before failing anything |
| **D** | A journal of provider operations, written before the call: TX-1 records an intent — operation, amount, **Kora's own reference**, sent to the provider as its idempotency key — `PENDING`, and each answer updates it; the record becomes one step of that journal | The only option that closes L-2 and G-1: even after a crash before the provider's reference came back, Kora's own reference lets it ask the provider what happened; `UNKNOWN` gets a way out | One more write per provider call; a schema to design; the provider must accept Kora's reference and be idempotent on it — the simulator does not today | **The direction.** The common ground of Step 4 (`idempotency_log`, "what to do if the provider answers after the timeout?"), Step 5 (a saga needs the persisted state of each step) and Step 6 (reconciliation compares this journal with the provider's reports) |
| **E** | Saga and outbox, Step 5 | The target | The most expensive, and it needs D anyway | Not an alternative to D: what follows it |

### 5.7 Decision — 2026-11-29: option A

The design does not change; only the record's lifetime now comes from its provider
(2026-11-30). The record is an audit row of what the provider authorized, and the
one carrier of a provider reference when a capture times out; the expiry job is correct, tested
and dormant. Three rules hold until option D replaces this design:

- **Never commit `AUTHORIZED` without changing the expiry job first.** Option C's double spend is
  what the current job would do to such a transaction the day TX-2 fails after a capture.
- **The record's lifetime comes from its provider**, through `expiresAt` and the provider's own
  configuration, never from a constant of Kora's.
- **L-2, L-3 and `UNKNOWN` stay accepted**, to be closed by Steps 4 to 6.

---

## 6. The operator reversal

`POST /admin/payments/{txId}/reverse` was reviewed end to end on 2026-11-23, at `42090b1`, then
hardened and **closed on 2026-11-25**: `ReverseAction` and its HTTP tests are commented out, so
the route does not exist and is absent from `/v3/api-docs`. `ReversePaymentService` and its unit
tests stay, as do `api-contract/admin.openapi.json` and its golden files, ready for the
reopening.

**Why it is closed.** A refused release raised what the code cannot answer alone: what a
reversal means. Three operations share the name — an authorization release (a void), a
post-capture reversal and a post-settlement refund — and ADR-002 departs from the code on two of
them: it asks the provider to confirm a post-capture reversal, which the code never calls, and it
limits that reversal to `CAPTURED`, while the code accepts every posted state up to `COMPLETED`.

| ID | Finding | Status |
|---|---|---|
| R-1 | The actor was declared by the client, in the body | **Closed** 2026-11-25: taken from the token |
| R-2 | No HTTP test | **Closed** 2026-11-25: eleven contract cases, an e2e journey, `admin.openapi.json` |
| R-3 | The provider's answer and its reference were ignored | **Closed** 2026-11-25, with L-13 |
| R-4 | The correlation id came from the body | **Closed** 2026-11-24: from the header |
| R-5 | Mistyped errors: an unknown transaction is an `ACCOUNT_NOT_FOUND`; a missing authorization an unmapped `IllegalStateException` (500, then 401 through N-4) | **Open**, waits for the reopening |
| R-6 | The provider branch is reachable by no flow: no transaction is committed `AUTHORIZED` (§5.4) | **Finding**, waits for §5 |
| R-7 | A posted reversal calls no provider: reversing a cash-out credits a wallet the provider already paid out (N-1) | **Decision pending**, an ADR |
| R-8 | Two operators reversing the same `AUTHORIZED` payment both call the provider | **Low**, unreachable while R-6 holds |

---

## 7. What comes next

Ordered by risk removed per unit of work. Done items are kept, marked, so the order stays
readable.

| Order | Work | Closes | Step |
|---|---|---|---|
| 1 | **A journal of provider operations written before the call**, keyed on Kora's own reference, and `capture` as a direct status query for providers that collect at `authorize` | L-2, L-3 detection, N-11 | 4 |
| 2 | **Server-side idempotency key**, bound to the user, that returns the original result | L-4 | 4 |
| 3 | **Abuse controls**: an attempt counter on OTP challenges, rate limits on `/auth/**` and on PIN checks | L-8, L-9 | 4 |
| 4 | **SMTP timeouts now**; the OTP mail delivered after commit through the outbox, with bounded retries | N-5 | 5 |
| 5 | **`/error` permitted**, pinned by a test | N-4 | — |
| 6 | **A trace id on every request**, read or write: Micrometer Tracing with the OpenTelemetry bridge, in the logs, a response header and every problem | first step of L-15 | 10, pulled forward |
| 7 | **Always-on business metrics**: commands, provider calls, stuck transactions, balance divergence | L-15, L-7 | 10, pulled forward |
| 8 | **Refine the reversal journey and reopen it**: an ADR on what a reversal means before and after capture, then typed errors | §6, R-5, R-7, N-1 | — |
| 9 | **100 req/s run on production-like infrastructure** | §4.4 | 3 (gate) |
| 10 | **Step 2 phase B**: `OpenWalletUseCase`, wallet lookup by phone, crossing classes to zero; fix the drift of §4.5 in `ROADMAP.md` | §4.5 | 2 |
| — | Done: the authorization window from each provider (N-11, in part, 2026-11-30), funds holds (L-1), database roles and append-only ledger (L-11, L-6), token hardening (L-10), error contract and correlation id (N-6 to N-9), reversal hardened then closed (R-1 to R-4, L-13) | | |

---

## 8. How this document changed

| Date | Basis | What happened |
|---|---|---|
| 2026-10-15 | `d28a6be` | First written: L-1 to L-15, decisions D-1 to D-12. 58 classes, 579 tests |
| 2026-10-17 | `6ead50e` | L-1, L-6, L-10, L-11, L-12 closed; L-5 and L-14 withdrawn; N-1, N-3, N-4 found. 62 classes, 621 tests |
| 2026-11-23 | `42090b1` | Status of every limit; the reversal reviewed end to end (R-1 to R-8); N-5 to N-9 found; E-1 and E-2 fixed. 78 classes, 855 tests |
| 2026-11-24 to 25 | #24 to #26 | Error contract and correlation id (N-6 to N-9 closed); the reversal hardened, then closed; every test renamed `should_…` and split into given, when, then |
| 2026-11-29 | `f0a1292` | The authorization record studied (N-11, option A); one two-phase contract for every provider, its window taken from the provider (§5.5); the document rewritten into one current state. 81 classes, 897 tests |
| 2026-11-30 | `feature/sequence-diagrams` | Each authorization's window taken from its provider: the hard-coded TTL closed (§5.4). 82 classes, 902 tests |

What v2 says that no longer holds:

| v2 says | Today |
|---|---|
| 547 tests, 54 classes | 897 test runs, 81 classes |
| An eleven-state machine | Twelve states, `UNKNOWN` reached on a provider timeout |
| Eleven classes cross the modules | Eight |
| No database-level enforcement | Append-only ledger, 12 `CHECK` constraints on enumerated columns, least-privilege role; double entry stays in the domain |
| `AuthorizationRecord` makes G-1 to G-4 auditable | It does not cover G-2 and G-3: it rolls back with TX-2 (L-2, §5) |
| `TransactionQueryPort` | `ReadTransactionRepository` and `ReadAccountRepository`, implemented by `JdbcRead*QueryAdapter` |

---

## 9. Method and verification

**Sources**: the code and tests at `f0a1292`, the full build of 2026-11-29, ADR-001 to ADR-009,
`ROADMAP.md`, `perf/PERF.md`, `docs/problems.md`, and the sequence diagrams.

**Three verification passes**, as for the first writing:

1. **Facts**: every count, file name, class and method was re-read in the source on 2026-11-29 —
   tests and classes per level, migrations, routes, ADRs, coverage figures from the build.
2. **Claims**: each open limit was traced through its code path, and each closed one to the
   test that pins it (§2.1, §2.2).
3. **Consistency**: every ID in §7 maps to a limit in §4 or §5, every decision in §3 to an ADR or
   to code, every closed limit in §2.2 to its date.

**Not verified by execution**: N-4, N-5 and the findings of §5 and §6 come from reading the
code; none is reproduced by a dedicated test. The load figures are those recorded in ADR-005,
not re-run.

---

*v1 — Step 1 snapshot · v2 — Steps 3 and 2A · v3 — first written at `d28a6be`, rewritten at `f0a1292` on 2026-11-29.*
*[github.com/Geekers-Joel237](https://github.com/Geekers-Joel237) · [geekersjoel237.substack.com](https://geekersjoel237.substack.com)*
