# CLAUDE.md

Guidance for Claude Code and for the automated review agents that audit diffs
against this file. Every statement describes code present on this branch.

Step numbers refer to `ROADMAP.md`, which is authoritative. This file numbers nothing
of its own — the two documents used to mean different things by "Step 2" (ADR-007).

## 1. Project overview

Kora Core is a Spring Boot wallet backend for mobile-money operations: cash-in,
cash-out, P2P transfer, balance, history; the operator reversal is closed. Money moves as
immutable double-entry ledger entries on a transaction walking an 11-state
lifecycle. Provider calls go to the provider of the payment method — Orange Money,
MoMo, card — and each one is a configurable stub, not a real provider.

## 2. Build & run

```bash
./gradlew build     # compile + full test suite + coverage gate (verifyCoverage)
./gradlew test --tests "*LedgerTest"
./gradlew unitTest  # the unit level alone, no Docker
./gradlew test --tests "com.geekersjoel237.koracore.payment.unit.*"    # one pyramid level
./gradlew bootRun   # :8081; reads .env directly. Services come from COMPOSE_PROFILES
./gradlew sonar     # CI only: analysis on SonarQube Cloud, fails when the quality gate fails
docker build -t kora-core:local .   # the production image: distroless, non-root (ADR-012)
```

CI is `.github/workflows/api-ci.yml`: `unitTest`, `build`, then `sonar` against SonarQube Cloud with
the `SONAR_TOKEN` secret (ADR-010, `docs/development/ci.md`). No SonarQube runs in the Compose stack.
A parallel job, *Monitoring configuration*, runs `promtool` on the alert rules and their tests,
`jq` on the Grafana routing and `alloy validate` on the agent (ADR-016).

Coverage floors live in `config/coverage-floors.properties`, a ratchet: the build fails below
one and prints the new value above it (`gradle/coverage.gradle`, `docs/development/testing.md` §4).

Tests ignore compose and start their own Testcontainers. `compose.yaml` does not
exist. Load tests: `perf/*.js`, run via `perf/*-run.sh`.

## 3. Stack

Java 21 · Spring Boot 4.0.11 · PostgreSQL + Flyway · springdoc-openapi 3.0.1 · jjwt 0.12.6 · Lombok · MapStruct 1.6.3 (+ `lombok-mapstruct-binding`) · JUnit 5 + Testcontainers 2.0.5, from the Boot BOM · JaCoCo 0.8.13.
Starters: webmvc, data-jpa, data-jdbc, security, validation, mail, actuator, flyway.
Test starters: test, testcontainers, webmvc-test and security-test — the web slice of the contract level.

## 4. Modules & layers

Root `com.geekersjoel237.koracore`. Three top-level packages, each with the same five
layers. Dependencies point inward only.

**They are not modules yet.** One Gradle project, one `@SpringBootApplication`, one
classpath — the boundary is asserted by a test, not enforced by the build — and `auth`
and `payment` still share domain models. Roadmap Step 2 is open; do not describe this
as a modular monolith.

| Module | Owns |
|---|---|
| `auth/` | identity, credentials, OTP challenge, tokens |
| `payment/` | accounts, ledger, transactions, provider, history |
| `shared/` | the kernel: money and identity value objects, CQRS contracts, transaction boundary, mail, expiring store |

**`shared/` names no module.** Not "almost none" — none, asserted by
`ModuleBoundariesTest` over `src/main` and over `shared/unit` and `shared/integration`
in the tests. The e2e harness is exempt: it drives the whole application over HTTP, so
it names both modules by construction.

Whatever `auth` and `payment` still take from each other is recorded in that same test
as an **equality**, so a new coupling fails the build and closing one fails it too.
Eight classes cross today, `Customer` and `Account` among them. That list is meant to
shrink, and Step 2 is finished when it is empty and each package is its own
application.

| Layer | Package | May depend on |
|---|---|---|
| Domain | `<module>/domain/` — `model`, `model/state`, `vo`, `enums`, `exception` | JDK and `shared/domain` only |
| Application | `<module>/application/` — `command/<intent>/` and `query/<intent>/`, nothing else; `cqrs` and `transaction` in shared, the kernel | domain + ports |
| Ports | `<module>/ports/in`, `<module>/ports/out` | domain + application |
| Adapters | `<module>/adapters/in/**`, `<module>/adapters/out/**` | everything inward |
| Config | `<module>/config/` | everything — it is the composition root |

`application/` and `ports/` name **no foreign type at all**: not Spring, not Jakarta,
not a JSON binding. `HexagonalArchitectureTest` collects every import that is neither
JDK nor ours and asserts the set equals `FRAMEWORK_ALLOW_LIST`, which is empty. Adding
an entry costs a line there and the sentence that justifies it.

The application layer is organised by business intent, command or query side first
(CQS today, CQRS later). An intent folder holds everything the intent is:

```
<module>/application/
├── command/<intent>/   XCommand · XService · XResult (when the command returns one)
└── query/<intent>/     XQuery · XService · XResult · the read model it needs
```

`payment/application/command/cashOut/` holds `CashOutCommand`, `CashOutService` and
`CashOutResult`; each money command has its own result, even while they are alike. The
`*Service` is the application service — the use case — and implements the intent's driving
port in `<module>/ports/in` (`CashOutCommandHandler`). The layout is a convention today;
Java module rules and ArchUnit will enforce it when the packages become modules (roadmap
Step 2). `shared/application` is the kernel — CQS contracts and the transaction boundary —
and is not organised by intent.

Application services are plain classes wired by hand in `config/`. Every use case is
instantiable in one line, with no container.

MapStruct maps at two boundaries, both in adapters, and nowhere else:

| Boundary | Mappers | Config | Fails the build on |
|---|---|---|---|
| In: request → command | `<module>/adapters/in/rest/mapping/*RequestMapper` | `RequestMapperConfig` | an unmapped command component **or** an unused request field |
| Out: snapshot ↔ entity | `<module>/adapters/out/persistence/mapping/*PersistenceMapper` | `PersistenceMapperConfig` | an unmapped entity or snapshot property; Lombok builders are disabled so the inherited `id` is mapped |

Conversions to value objects (`Id`, the correlation id, `Pin`, `OtpCode`, `RefreshToken`,
`PaymentMethod`) are named methods in `RequestConversions` and the modules'
`*RequestConversions`. An update of a managed entity is a named method on the entity
taking plain values, never a mapper. Responses are built by hand in `*Response.from(...)`.

## 5. Domain vocabulary

Use these names. `Order`, `PaymentPart`, `Money`, `ProviderReference`, `IdempotencyKey`
and `Otp` do not exist here.

| Type | Role |
|---|---|
| `Transaction` | Aggregate root of a money movement; owns ledger entries, state, history |
| `LedgerEntry` | One ledger entry, `DEBIT` or `CREDIT`; append-only. Table `ledger_entries` |
| `Ledger` | Owns everything a transaction does to money: `initiate`, `hold`, `post`, `capture`, `release`, `reverse`. Writes the entries and moves the accounts in the same call |
| `Account` | A view on a customer's funds: ledger balance (the cache), reserved amount, `available()`. Knows no transaction. `CUSTOMER_ACCOUNT` or `FLOAT_ACCOUNT` |
| `TrxStateHistoric` | Immutable audit row emitted on every state transition |
| `AuthorizationRecord` | Provider authorization with TTL, used when capture fails |
| `FundsHold` | Funds set aside on a customer wallet while a debit awaits the provider (ADR-008): `ACTIVE`, then `CONSUMED` with the ledger entries or `RELEASED` on a known failure. Table `funds_holds`. Not a ledger entry. Placed, captured and released by the `Ledger`; an `Account` is loaded with the sum of its `ACTIVE` holds as its reserved amount, never stored |
| `Customer`, `User` | Identity and credentials |
| `Amount` | `record(BigDecimal value, String currency)` — the money type; `Balance` wraps one and returns new instances from `credit()` / `debit()` |
| `Id`, `PhoneNumber`, `Pin` | Kernel value objects; `Id` is the business identifier. `PhoneNumber` is `(prefix, number)` and is the wallet identifier |
| `OtpCode`, `OtpPurpose` | Auth value objects. `OtpCode` is both the issued and the submitted code — the store owns the lifetime |
| `Tokens`, `AccessToken`, `RefreshToken` | Opaque credentials handed to and from `TokenIssuer`. What a token is made of — its use, its signing key, its `jti` — is the JWT adapter's business; the domain and the use cases never look inside |
| `AccountType` | Payment value object |
| `CustomerStatus` | What a customer sees of the 12 states: `PENDING`, `COMPLETED` (from capture on), `FAILED`, `REFUNDED`. Not persisted |
| `PaymentMethod` | Enum `CARD`, `ORANGE_MONEY` (`OM`), `MOBILE_MONEY` (`MOMO`), `WALLET` |
| `TransactionState` | Interface with 12 singletons: `INITIALIZED`, `AUTHORIZED`, `CAPTURED`, `SETTLEMENT_PENDING`, `SETTLED`, `COMPLETED`, `FAILED`, `AUTHORIZATION_FAILED`, `CAPTURE_FAILED`, `SETTLEMENT_FAILED`, `REVERSED`, `UNKNOWN` |

Kernel contracts:

| Type | Role |
|---|---|
| `Command<R>` / `CommandHandler<C,R>` | A write, and the one use case that answers it. Carries a `correlationId` |
| `Query<R>` / `QueryHandler<Q,R>` | A read. No correlation id: nothing to correlate, no replay to refuse |
| `PagedQuery<T>` / `Pagination` / `PageResult<T>` | Keyset paging, opt-in. `Pagination` holds the limit rules: default 20, max 100; one extra row is fetched so `PageResult.hasNext` needs no `COUNT(*)`. The cursor itself is the module's |
| `TransactionBoundary` | Runs a supplier in one transaction. **Not a Unit of Work** (ADR-007) |
| `MailPort` / `Mail` | Sends a written message. Composition belongs to the caller |
| `ExpiringStore<V>` | Keyed store whose entries expire; the value is opaque |
| `BusinessException` | The domain refused. Throwing one inside a boundary rolls it back. Abstract: each refusal declares its `code()`, the stable name `docs/problems.md` documents |
| `RetryExhaustedException` | Retries ran out. Nothing was refused — 503, not 4xx |

Every aggregate exposes `snapshot()` returning an inner record, plus a static
`createFromSnapshot(...)` for reconstruction from persistence.

## 6. Non-negotiable invariants

| Invariant | Enforced today |
|---|---|
| `SUM(DEBIT) == SUM(CREDIT)` per transaction and currency | Domain: `Transaction.verifyDoubleEntry()` runs after every `recordDoubleEntry()`. No DB constraint. Asserted in `FinancialInvariantsDbTest` and `MoneyIntegrityE2ETest` |
| Ledger entries are append-only; a correction is a compensating entry | `Ledger.reverse()` writes a mirrored pair; `JpaTransactionRepository.save()` only appends. The database refuses any `UPDATE` or `DELETE` on `ledger_entries` and `trx_state_historics` — a soft delete included — through the triggers of `V202610171900__make_ledger_append_only.sql`, and `ck_ledger_entries_amount` refuses a negative amount. The join column of `TransactionEntity.entries` is read-only, so Hibernate never re-points an entry. Asserted in `AppendOnlyLedgerDbTest` |
| Ledger entries are the source of truth for balance | Domain + ADR-001. `accounts.balance_amount` is a denormalized read cache updated in the same transaction as the ledger write; on divergence, `LedgerEntry` rows win. It is **not** derived on read |
| Float account is unbounded | `Account.debit()` and `Account.credit()` are no-ops for `FLOAT_ACCOUNT`, and it cannot be reserved, so its `balance_amount` stays 0; audit it through `ledger_entries` |
| Money is `BigDecimal`, never `double` or `float` | `Amount.value` is `BigDecimal`; all money columns are `NUMERIC(19,4)` |
| Currency is mandatory; cross-currency arithmetic forbidden | `Amount` compact constructor rejects a blank currency; `add` / `subtract` / `isGreaterThan*` throw `CurrencyMismatchException` |
| No illegal state transition | Each `*State` class validates its own successors and throws `InvalidStateTransitionException`. Legal edges: INITIALIZED to AUTHORIZED, FAILED, AUTHORIZATION_FAILED, UNKNOWN; AUTHORIZED to CAPTURED, FAILED, AUTHORIZATION_FAILED, CAPTURE_FAILED, REVERSED, UNKNOWN; CAPTURED to SETTLEMENT_PENDING, CAPTURE_FAILED, REVERSED; SETTLEMENT_PENDING to SETTLED, SETTLEMENT_FAILED, REVERSED; SETTLED to COMPLETED, REVERSED; COMPLETED to REVERSED. UNKNOWN leads nowhere yet: its exits come with reconciliation |
| No provider network call inside a DB transaction | `CashInService`, `CashOutService` and `ReversePaymentService` split into TX-1 (~10 ms) / provider I/O (~1 400 ms, zero connections held) / TX-2 (~20 ms). Per ADR-004, a class-level `@Transactional` produced p95 60 000 ms and a 73.93 % error rate at 25 req/s through HikariCP pool exhaustion |
| A rollback happens by throwing | `BusinessException` — or any unchecked throwable — inside `TransactionBoundary.execute` discards the writes; returning normally commits. The port hands out no transaction status, so throwing is the only way for a use case to abort. Pinned in `SpringTransactionBoundaryTest` against a recording transaction manager |
| Retry wraps the boundary, never the reverse | `ConcurrentUpdateException` surfaces at commit, so the transaction is already dead. Retry is scoped to the phase that is safe to replay — TX-2, after the provider answered (ADR-007) |
| An access token and a refresh token are never interchangeable | `JwtTokenIssuer` signs each use with its own key — `kora.security.jwt.access-secret` and `refresh-secret`, which `SecurityProperties` refuses to start with equal — and checks a `typ` claim on top. Each is refused at the other's door with 401. Asserted in `JwtTokenIssuerTest` and `AuthE2ETest` |
| A refresh token is honoured only while the server remembers it | Every refresh token is a row in `refresh_tokens`, keyed by its `jti`. `POST /auth/logout` revokes its whole family — every token descended from the same login |
| No debit spends funds an in-flight debit holds | `Account.debit` and `Account.reserve` refuse anything beyond `available()`, the ledger balance minus the reserved amount. The cash-out places its `FundsHold` (`Ledger.hold`) in TX-1 under the wallet lock (`findByCustomerIdForUpdate`); a transfer locks the payer, a reversal locks the account it debits (`findByIdForUpdate`). Asserted end to end in `ConcurrentDebitE2ETest` (L-1) |
| A hold is resolved with its outcome, never by time | `CONSUMED` in TX-2 by `Ledger.capture`, which writes the entries and debits the reserved amount in the same call; `RELEASED` in the transaction that records a provider failure, when a reversal releases the provider's hold, or when the expiry job fails an `AUTHORIZED` payment whose authorization outlived its TTL. Nothing expires a hold; one left `ACTIVE` by a crash stays until resolved |
| A refresh token is exchanged once; a replay ends its session | `RefreshTokenStore.consume` marks the token used in one conditional `UPDATE`, so of two exchanges exactly one wins. A second exchange revokes the family through `revokeFamilyOfReplayed` — the only `@Transactional` in `src/main`, `REQUIRES_NEW`, so the revocation survives the 401 that rolls the caller back. Asserted end to end in `AuthE2ETest` |
| The application connects as a role that cannot change the schema | `docker/postgres/initdb/10-kora-roles.sh` creates `kora_migration`, owner of the schema, which runs Flyway, and `kora_app`, which serves traffic. `V202610171921__grant_application_role.sql` gives `kora_app` `SELECT`, `INSERT`, `UPDATE`, `DELETE` on every table, present and future, except `flyway_schema_history`, and no `UPDATE` or `DELETE` on `ledger_entries` and `trx_state_historics`. Not the owner, it can neither `CREATE`, `ALTER`, `DROP` nor `TRUNCATE`, nor disable the append-only triggers. A third role, `kora_monitor`, member of `pg_monitor`, reads statistics for the monitoring agent and never a row (ADR-016). Every test connects as `kora_app` through `KoraPostgres`; asserted in `ApplicationDatabaseRoleTest` and `MonitoringDatabaseRoleTest` |
| A provider timeout is not a refusal | `PaymentTimeoutProviderException`, a subclass of `PaymentProviderException`, is caught before it at every provider call and moves the transaction to `UNKNOWN` (`markUnknown()`): from `INITIALIZED` on `authorize`; from `AUTHORIZED` on `capture`, after the `AuthorizationRecord` keeps the provider reference; from `AUTHORIZED` on `reverse`. A cash-out hold stays `ACTIVE`. Any other provider error keeps its failed state, and reaches HTTP as 502. Asserted in `PaymentUseCaseTest` and `ProviderFailureE2ETest` |
| An enumerated column holds only values the domain defines | Eleven `CHECK` constraints, `ck_<table>_<column>`, added by `V202609071725__constrain_enum_columns.sql` over `users.role`, `users.status`, `accounts.resource_type`, `transactions.state` / `type` / `payment_method`, `ledger_entries.type`, `trx_state_historics.old_state` / `new_state` / `triggered_by`, `authorization_records.status`. `EnumColumnConstraintsDbTest` in `auth` and in `payment` reads `pg_get_constraintdef` and asserts the constraint's literals **equal** the Java values, so a constant added on either side alone fails the build. Native `CREATE TYPE … AS ENUM` was rejected: no `DROP VALUE` exists, and it would put `@JdbcTypeCode(NAMED_ENUM)` in ten entities. The `currency` columns are deliberately out — currency is not a closed set here |

## 7. Review rules

Assertions to apply to a diff. Each one is decidable by reading the diff alone.

1. A file under `<module>/domain/` that imports `org.springframework.*` is a defect.
2. A file under `<module>/application/` or `<module>/ports/` that imports any type
   outside the JDK and `com.geekersjoel237.koracore` is a defect unless it is added to
   `FRAMEWORK_ALLOW_LIST` in the same diff, with its justification.
3. A file under `shared/` that imports `koracore.auth.*` or `koracore.payment.*` is a
   defect. The only exception is the e2e harness, `shared/e2e/`.
4. A call to `ProviderPort.authorize` / `capture` / `reverse` placed inside a
   `boundary.execute(...)` lambda, or inside a method annotated `@Transactional`,
   is a defect.
5. `retry.execute(() -> boundary.execute(...))` is correct.
   `boundary.execute(() -> retry.execute(...))` is a defect.
6. A `double` or `float` used for a monetary value, anywhere, is a defect.
7. Comparing or combining two `Amount` values through `.value()` instead of the
   `Amount` methods bypasses the currency check and is a defect.
8. A state change written as a direct field assignment instead of going through
   the named methods on `Transaction` (`authorize()`, `capture()`, `settle()`,
   `markCompleted()`, `reverse()`, `markUnknown()`, `fail*()`) is a defect.
9. Any `UPDATE` or `DELETE` on `ledger_entries` or `trx_state_historics`, and any
   `clear()` or `remove()` on the entries collection of `Transaction` or
   `TransactionEntity`, is a defect.
10. A change to `accounts.balance_amount` not paired with `LedgerEntry` rows written
    in the same transaction is a defect.
11. An `*Action` class in `<module>/adapters/in/rest/api/**` containing branching on
    domain state, arithmetic, or repository access is a defect — it may only build a
    command through its module's `*RequestMapper` (or a query), delegate, and map the
    result. Naming more than one driving port is a defect too.
12. An application service in `<module>/application/{command,query}/<intent>/` that imports
    another application service, or a second driving port, is a defect.
13. A command, port, or domain type accepting a raw `String` where a domain type
    exists (`Id`, `Amount`, `PaymentMethod`, `PhoneNumber`, `Pin`) is a
    defect. Conversion happens once, at the web edge: a command is built by the module's
    MapStruct `*RequestMapper` (`<module>/adapters/in/rest/mapping/`), never by the
    request record, which carries only its shape and its validation. The history query
    is still built by `HistoryRequest.toQuery()`, whose parsing errors are contracted.
14. A new or altered table column without a new
    `V<yyyyMMddHHmm>__snake_case.sql` under `src/main/resources/db/migration/`
    is a defect. `ddl-auto` must stay `validate` in `application.yaml` and
    `none` in `src/test/resources/application-test.yaml`.
15. A new domain exception without a matching `@ExceptionHandler` entry in the module's
    handler (`AuthExceptionHandler`, `PaymentExceptionHandler`) or in
    `SharedExceptionHandler` is a defect. So is one whose `code()` is missing from
    `docs/problems.md`, or a handler that names a code instead of asking `ex.code()`; only
    a framework failure, which has no `code()`, is given its code in the handler.
16. New domain behaviour without a Spring-free unit test is a defect.
17. A test placed outside `<module>/{unit,integration,contract,e2e}/` is a defect, as is a
    `@SpringBootTest` under `unit/`, an HTTP client under `integration/`, or a database or
    a server under `contract/`.
18. A constant added to or removed from a persisted enum — `Role`, `UserStatus`,
    `ResourceType`, `TransactionType`, `PaymentMethod`, `LedgerEntryType`,
    `TriggerSource`, `AuthorizationStatus`, `HoldStatus` — or a singleton added to or removed from
    `TransactionState`, without a migration in the same diff dropping and re-adding
    the matching `ck_<table>_<column>` constraint, is a defect.
19. A new enumerated column whose migration carries no `ck_<table>_<column>`
    constraint, and no matching equality assertion in the module's
    `EnumColumnConstraintsDbTest`, is a defect.
20. Token protocol vocabulary — a token's use or type, its `jti`, a signing key,
    `refresh_tokens` — named outside `auth/adapters/out/security/` and
    `auth/adapters/in/security/` is a defect. Swapping the JWT adapter for an OAuth2
    server must not touch the domain, the use cases or `TokenIssuer`.
21. `@Transactional` in `src/main` anywhere but
    `RefreshTokenStore.revokeFamilyOfReplayed` is a defect. A use case's transaction
    goes through `TransactionBoundary`.
22. A migration that grants `${app_role}` a right beyond `SELECT`, `INSERT`, `UPDATE`,
    `DELETE`, or a new append-only table without a `REVOKE UPDATE, DELETE` from it, is a
    defect. So is code in `src/main` connecting with the migration credentials outside
    the `perf` profile.

## 8. Testing strategy

83 test classes under `src/test/java`. The tree states the pyramid level first, and
`TestPyramidTest` checks that the statement is true.

```
src/test/java/com/geekersjoel237/koracore/
└── <module>/            auth · payment · shared
    ├── unit/            domain · application · doubles · (auth: config) · (shared: adapters, ports, architecture)
    ├── integration/     persistence · query · (auth: security)
    ├── contract/        payment and the shared harness; auth has none yet, by decision
    └── e2e/
```

Within a level, files are grouped by type, then by concern — `payment/unit/domain/`
splits into `account`, `ledger`, `transaction`, `authorization`, `hold`.

Every test, at every level, is named `should_<expected behaviour>` and its body is split by
exactly three markers, in this order: `// given`, `// when`, `// then`. A refusal is caught in
the `when` with `catchThrowable` and asserted in the `then`; `assertThatThrownBy` is not used.
These markers are the only comments a test carries: what a comment would explain goes in a
`describedAs` on the assertion it justifies. The convention is applied by review, not by a
build rule; `docs/development/testing.md` §2 shows the shape.

- **Unit** — plain JUnit 5, no Spring context. Ports faked by the in-memory out
  adapters in `<module>/unit/doubles/`. No `@SpringBootTest`, no container, asserted.
- **Integration** — extends `AbstractRepositoryTest`: `@SpringBootTest` +
  `@Transactional` + `@ActiveProfiles("test")` + `@Import(TestMailConfig.class)`, with
  a static `PostgreSQLContainer` started by `KoraPostgres` on the image `docker-compose.yml` declares, which
  runs the production role script and wires the datasource as `kora_app` and Flyway as
  `kora_migration` via `@DynamicPropertySource`. A test that must act as the owner — the
  append-only trigger, an injected failure, the e2e `TRUNCATE` — asks `KoraPostgres` for
  that connection. No HTTP, asserted. `@DataJpaTest` and
  `@AutoConfigureTestDatabase` are gone in Spring Boot 4 — do not reintroduce them.
- **Contract** — `@ContractTest(<actions>)` from `shared/contract/`: the HTTP boundary of
  the payment journey with everything real down to the driving ports — dispatcher, JSON,
  bean validation, the security filter chain, the exception handlers — and the driving
  ports replaced by `ProgrammableCommandBus` and the query doubles. Tokens come from the
  real `JwtTokenIssuer`. No database, no server, asserted. Each case is compared, status,
  content type and body, to a committed file under `src/test/resources/contracts/`; a
  difference writes a `*.received.json` beside it and fails. `PaymentOpenApiContractTest`
  compares `/v3/api-docs` to `api-contract/payments.openapi.json`, the customer journey the
  mobile client consumes, and asserts that the responses it declares are exactly the ones its
  contracts observe. `AdminOpenApiContractTest` does the same for
  `api-contract/admin.openapi.json`, the operator surface the mobile client never sees; it is
  commented out while the reversal endpoint is closed. A boundary changes only through a reviewed diff
  of those files.
- **E2E** — extends `AbstractE2ETest`: `@SpringBootTest(RANDOM_PORT)` over real HTTP
  with `RestTemplate`; isolation by `TRUNCATE` in `@BeforeEach`, not by rollback.
  `KoraCoreApplicationTests` starts its own container through `KoraPostgres` too.

Flyway owns the schema in tests exactly as in production.

Structural rules live in `shared/unit/architecture/`: `HexagonalArchitectureTest`
(layers and the allow-list), `ModuleBoundariesTest` (kernel purity and the recorded
couplings), `TestPyramidTest` (the tree above), `ConfigurationHygieneTest`,
`MigrationNamingConventionTest`.

## 9. Known gaps — do not report

Deliberate and tracked. Do not raise them on a PR.

- No idempotency store: a client retry can create duplicate `INITIALIZED`
  transactions. Roadmap Step 4 — deliberately not folded into the command bus.
- No recovery for a crash between TX-1 and TX-2, and no TX-2 retry after provider
  success (ADR-004 G-1 to G-4, L-3). Accepted: the transaction stays `INITIALIZED`, and a
  cash-out's funds hold stays `ACTIVE` until resolved by hand. Recovery comes with the
  cash-out saga and its compensations once the flow is event-driven (roadmap Step 5);
  reconciliation (Step 6) catches what is left.
- A provider success whose TX-2 fails leaves no internal trace: the transaction stays
  `INITIALIZED`, the provider reference is lost, and `AuthorizationRecord` — created in
  TX-2 — rolls back with it (L-2). Accepted: the reconciliation engine of roadmap Step 6
  catches it after the fact as `MISSING_INTERNAL`. Reproduced by
  `ProviderSuccessLostE2ETest`, disabled.
- A transaction left `UNKNOWN` by a provider timeout stays there: `UnknownState` refuses
  every transition until reconciliation (roadmap Step 6) defines how it is resolved, and a
  cash-out hold stays `ACTIVE` meanwhile. The expiry job leaves it alone: its authorization stays
  `ACTIVE`, so reconciliation keeps the provider reference.
- `PaymentProviderRouter`, the only `PaymentProviderPort`, sends every step of a payment to
  the provider of its method: `OrangeMoneyProvider`, `MomoProvider`, `CardProvider`. `WALLET`
  has none, a transfer never leaves Kora. All three compose `MobileMoneyPaymentProviderAdapter`,
  a latency-simulating stub, not an HTTP client, and have no circuit breaker.
- `InMemoryExpiringStore` holds OTP codes in one JVM's heap. Single-instance only;
  Redis replaces it by changing one `@Bean` line in `AuthUseCaseConfiguration`.
- `SETTLEMENT_PENDING` to `SETTLED` is not automated; the reconciliation engine is
  roadmap Step 6.
- The double-entry invariant has no database-level constraint; it stays in the domain.
  Append-only and non-negative amounts are enforced by the database since
  `V202610171900__make_ledger_append_only.sql`, enumerated columns since
  `V202609071725__constrain_enum_columns.sql`. The owner role can still `TRUNCATE` them;
  the application role cannot.
- Nothing compares `accounts.balance_amount` with the ledger sum, and the float account's
  position is visible only through `ledger_entries` (L-7). Deferred: a scheduled,
  detection-only check comes with the balance snapshots of roadmap Step 6.
- A deterministic lock order for crossing transfers is not implemented; a deadlock
  surfaces as `ConcurrentUpdateException` and is retried.
- `auth -> payment` and `payment -> auth` couplings remain, listed and asserted in
  `ModuleBoundariesTest`. Closing them needs a published `OpenWalletUseCase` and a
  wallet lookup by phone number.
- Access tokens are not stored: after a logout, one stays valid until it expires, at
  most 15 minutes. Checking them per request would put a database read on every call.
- Amounts cross the API as whole major units (`multipleOf: 1` in `api-contract/payments.openapi.json`,
  `@Digits(fraction = 0)` on requests): XAF, the only currency, has no minor unit. Moving to integer
  minor units with the ISO 4217 exponent is planned; it changes every amount field and is a
  versioned API change, never an in-place one.
- Expired `refresh_tokens` rows are never purged.
- Two concurrent exchanges of the same refresh token count as a replay and end the
  session. The mobile client sends one refresh at a time (`mobile/docs/06-architecture.md`).
- The operator reversal endpoint, `POST /admin/payments/{txId}/reverse`, is closed since 2026-11-25 until
  the journey is refined: `ReverseAction` and its HTTP tests (`ReverseContractTest`,
  `ReverseE2ETest`, `AdminOpenApiContractTest`) are commented out, so the route does not exist
  and is absent from `/v3/api-docs`. `ReversePaymentService` and its unit tests stay, as do
  `api-contract/admin.openapi.json` and `contracts/admin/`, ready for the reopening. Open:
  what a reversal means before and after capture, a refused release, the remaining findings
  of the state of view v3, §6.

## 10. Key files

- `ROADMAP.md` — 10-step evolution plan, authoritative numbering
- `docs/README.md` — the map of every document
- `docs/engineering-standards.md` — principles, definition of done, testing strategy, DDD/SOLID rules, project conventions
- `CONTRIBUTING.md` — the contribution workflow: Git Flow, Conventional Commits, gates, pull request checklist
- `docs/development/` — `local-setup.md` (environment, Compose, profiles, configuration assignment), `testing.md` (levels, how a test is written, coverage gate, API contract), `database.md` (migration naming, enum constraints, roles), `ci.md` (the pipeline, SonarQube Cloud), `deployment.md` (the image, the production stack), `monitoring.md` (what is measured, the alerts, loading and testing rules), `incident-response.md` (from a symptom to a procedure, secrets rotation, the post-mortem), `troubleshooting.md`; configuration assignment and migration naming are both test-enforced
- `SECURITY.md` — vulnerability reporting, through GitHub private reporting
- `docs/problems.md` — the catalog of error codes: one entry per `code()`, each the target of a problem's `type`
- `docs/kora-core-state-of-view-v3.md` — the current state at `f0a1292`, rewritten
  2026-11-29 from the review of `d28a6be`: what holds, the decisions and their price, the
  limits still open, what Kora knows of a provider operation, what comes next. Every limit
  keeps its ID; a closed one keeps its date and its evidence.
  `docs/kora-core-state-of-view-v2.md` is the Steps 2 and 3 retrospective and
  `docs/kora-core-state-of-view.md` the Step 1 snapshot, both kept unedited
- `docs/adr/` — ADR-001 immutable ledger and balance cache · ADR-002 payment lifecycle
  and locking · ADR-003 single-call payment API · ADR-004 micro-transaction model ·
  ADR-005 load-test calibration · ADR-006 compose topology ·
  ADR-007 hexagonal before modular · ADR-008 funds holds · ADR-009 single roadmap ·
  ADR-010 SonarQube Cloud, analysed in CI · ADR-011 Git Flow enforced by CI and rulesets ·
  ADR-012 production image and server stack · ADR-013 continuous deployment from a release tag ·
  ADR-014 nightly encrypted backups, checked by restoring them ·
  ADR-015 point-in-time recovery with WAL-G
- `src/main/resources/db/migration/` — `V202605270702__initial_schema.sql` creates the
  whole schema; `V202609051542__rename_ledger_vocabulary.sql` renames `operations` to
  `ledger_entries` and `from_id`/`to_id` to `from_account_id`/`to_account_id`;
  `V202609071725__constrain_enum_columns.sql` closes every enumerated column with a
  `CHECK`, and its header records why not a native `ENUM` type;
  `V202610131159__allow_unknown_transaction_state.sql` re-adds the three state
  constraints with `UNKNOWN`; `V202610161900__create_refresh_tokens.sql` creates the
  JWT adapter's own table, one row per refresh token issued, with its family, its use
  and its revocation; `V202610171530__create_funds_holds.sql` creates the funds holds of
  ADR-008, with `ck_funds_holds_status` and at most one active hold per transaction;
  `V202610171900__make_ledger_append_only.sql` refuses `UPDATE` and `DELETE` on
  `ledger_entries` and `trx_state_historics`, and negative ledger amounts;
  `V202610171921__grant_application_role.sql` grants the application role its DML rights,
  the role names coming from Flyway placeholders. `docker/postgres/initdb/10-kora-roles.sh`
  creates both roles on a fresh volume, and transfers ownership when run by hand on an
  existing one
- `perf/PERF.md`, `perf/SIMULATION.md` — load-test procedure
