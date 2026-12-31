# Changelog

Releases of the Kora Core API, tagged `api/vX.Y.Z` on `main` (`CONTRIBUTING.md` §3). The mobile app
is released on its own line, `mobile/vX.Y.Z`.

## api/v0.5.1 — 2026-12-31

Operations only, and deployed with the usual approval: nothing to do by hand on the server.

### Fixed

- The monitoring agent restarted in a loop and the server sent no metric: it ran as root without
  capabilities, which cannot enter the `/var/lib/alloy` its image gives to the user `473`. It now
  runs as that user, and as root no longer.
- The first load into a new stack refused the second rule group with a 404, the folder `kora`
  created by the first one not yet found. The release creates the folder first, and checks the
  data source's uid before using it.
- The dashboards were imported outside the folder `kora`; they now go into it.

## api/v0.5.0 — 2026-12-31

Operations only: no change to the API or the database schema. **Deploying it is not the usual
approval alone**: phase 11 of `docs/development/server-setup.md` is followed in its order — the
accounts and the environment `grafana-cloud`, the monitoring role's password, `alloy.env` and
the textfiles first, the stack stopped by hand right before the approval, because `kora-net`
changes subnet.

### Delivery

- Production monitoring, levels 1 and 2: the machine and each service, collected by Grafana
  Alloy and sent to Grafana Cloud; 24 alert rules, tested by `promtool` in CI, routed to Discord;
  an external probe of the new public `/health`; the dashboards *Kora — Machine* and *Kora — Services* (ADR-016,
  `docs/development/monitoring.md`).
- A `kora_monitor` database role, member of `pg_monitor`, which reads statistics and never a row.
- The containers on `kora-net` at fixed addresses; Caddy serves its metrics on an internal port.
- The backups record the time of their last success; a timer records the containers' state.
- A CI job, *Monitoring configuration*, required on `develop` and `main`.
- Each release loads its alert rules, routing and dashboards into Grafana Cloud, from a GitHub
  environment `grafana-cloud`, once its deployment is green.
- The incident runbook (`docs/development/incident-response.md`) and the production deployment
  diagram (`docs/architecture/deployment-diagram.md`).

### Fixed

- Two vulnerabilities the image scan refused: Spring Boot 4.0.11 brings Tomcat 11.0.30, fixing
  CVE-2026-118028 in the `RewriteValve`, which Kora does not use; the distroless base moves to a
  digest carrying glibc `2.41-12+deb13u6`, fixing CVE-2026-136270.

## api/v0.4.1 — 2026-12-06

### Fixed

- WAL-G could not reach Backblaze B2: the Debian PostgreSQL image ships no certificate
  authorities, so every TLS connection failed and nothing was archived. The PostgreSQL container
  and the weekly restore check now mount the host's bundle read-only (ADR-015).

Deployed with the usual approval: PostgreSQL is recreated with the new mount, on the same image
and volume, so no reindex.

## api/v0.4.0 — 2026-12-06

Operations only: no change to the API or the database schema. **Deploying it is not the usual
approval alone**: PostgreSQL changes image, and phase 10 of `docs/development/server-setup.md` is
followed in its order — WAL-G and `walg.env` on the server, the switch and the reindex with the
application stopped, and only then the approval.

### Delivery

- Point-in-time recovery: every WAL segment archived by WAL-G within a minute, encrypted, to
  Backblaze B2; a base backup every night, seven kept; the weekly check replays the archive too
  (ADR-015).
- PostgreSQL moves from the Alpine to the Debian image, the same 17.7: WAL-G is built for glibc.
  An existing volume is reindexed once, the application stopped (`docs/development/server-setup.md`
  §10.3).
- Every CI job but the deployment blocks outbound traffic outside its own allow-list.
- The server setup, from a new VPS to the first deployment, as a step-by-step runbook
  (`docs/development/server-setup.md`).

## api/v0.3.0 — 2026-12-06

The first release of the API, and the first deployed to production. It carries roadmap Steps 0, 1
and 3, and phase A of Step 2 (`ROADMAP.md`).

### The wallet

- Registration, one-time code by mail, login; access and refresh tokens, each signed with its
  own key; refresh tokens rotated, a replay ending the session; logout revoking the session.
- Cash-in, cash-out and P2P transfer, with balance and keyset-paged history.
- An immutable double-entry ledger: append-only, enforced by the database; debits equal credits
  for every transaction; the balance a cache of the ledger (ADR-001).
- A 12-state payment lifecycle (ADR-002), the provider called outside any database transaction
  (ADR-004); a provider timeout leaves the payment `UNKNOWN`, never failed.
- Funds held while a cash-out awaits its provider, so no debit spends what another is paying out
  (ADR-008).
- Each payment method routed to its provider — Orange Money, MoMo, card — each a configurable
  stub; each authorization lives as long as its provider says.
- Every refusal an RFC 9457 problem with a stable code (`docs/problems.md`), and a correlation id
  on every write.
- The application connects as a role that cannot change the schema.

### Quality and delivery

- Four test levels — unit, integration, contract, end to end — on the PostgreSQL image production
  runs; coverage ratchet; the published API contract compared to the running API.
- Every pull request: the full build, SonarQube Cloud's quality gate, the image built and scanned
  by Trivy, Git Flow checks on branch, commits and workflows (ADR-010, ADR-011).
- A distroless, non-root image behind Caddy and TLS, on hardened containers (ADR-012).
- Release from a tag: image scanned, published with its SBOM and signed provenance, deployed by
  digest after approval, rolled back automatically if unhealthy (ADR-013).
- Nightly encrypted off-site backups, restored every week to prove the ledger balances (ADR-014).

### Known limits

The operator reversal is closed until its journey is refined. Reconciliation, idempotency keys
and recovery from a crash between the two transactions of a payment are later steps; the full list
is in `CLAUDE.md` §9 and the state of view v3.
