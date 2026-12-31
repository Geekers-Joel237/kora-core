# ADR-016 — Infrastructure Monitoring: One Agent on the Server, Everything Else Off It

**Date**: 2026-12-12, revised 2026-12-24 and 2026-12-31
**Status**: Proposed
**Authors**: Kora Core Engineering — Ivan Joël Tchatchoua Bayon
**Related**: ADR-012 — The server stack · ADR-014, ADR-015 — Backups ·
`docs/development/monitoring.md` · `docs/development/incident-response.md` ·
`docs/development/server-setup.md` phase 11

---

## Context

Nothing watches production. An outage is found by a customer; only backup failures reach Discord
(`incident-response.md` §9). Load tests against production come next, and they need to show where
the server gives way, not only that it does.

The server is one Contabo VPS, 4 vCPU and 8 GB, shared with other tenants; the application holds
1.5 GB of it. One maintainer runs it. The project pays for no service.

Monitoring is planned in four levels: **1** the machine, **2** each service of the infrastructure,
**3** the application, technical then business, **4** the business KPIs and SLOs of roadmap Step 10.
This record decides levels 1 and 2, and the shape the next two must fit in. The roadmap's end state
weighs on it: services extracted with distributed tracing (Step 7), Kubernetes (Step 9),
centralised logs without PII and access-controlled dashboards (Step 10).

## Decisions

| Decision | Rejected alternative | Why |
|---|---|---|
| **Storage, alerting and dashboards off the server, in Grafana Cloud's free tier** | Prometheus, Alertmanager and Grafana on the VPS | On the VPS they compete for the 4 vCPU a load test measures, die with the server they watch — the worst case would need a third-party dead man's switch anyway — and add an admin interface to secure. Off it, a dead server is an absence of data, which alerts by itself, and the dashboards open from a phone behind Grafana's login with nothing published |
| **One agent, Grafana Alloy, in the Compose stack** | `node_exporter`, `postgres_exporter` and `blackbox_exporter` side by side | One container to pin, scan and upgrade instead of three; about 150 MB, against about 700 MB for a self-hosted stack. Its exporters are the Prometheus ones embedded, so metrics keep their standard names and the community's alert rules and dashboards apply |
| **Alloy** | the OpenTelemetry Collector (contrib) | The Collector's receivers name metrics by OpenTelemetry's conventions, not Prometheus's: every proven rule and dashboard would be rewritten. Alloy is itself a distribution of the Collector: the traces of Step 7 and the logs of Step 10 go through the same agent, and it deploys as a DaemonSet in Step 9. Its configuration language is its own — the one file to rewrite if the agent changes |
| **Alloy** | Grafana Agent; Telegraf; Vector; Netdata | Grafana Agent reached its end of life in 2025, Alloy replaces it. Telegraf belongs to the InfluxDB ecosystem, kept for local k6 runs only. Vector is built for logs. Netdata has its own data model, ill-suited to alert rules versioned in PromQL |
| **Container state from a host script**, `deploy/kora-container-metrics.sh`, every 15 s: `docker inspect` and the cgroup, written to the textfile directory | cAdvisor, embedded in Alloy | Alloy's cAdvisor requires a **privileged** container and the Docker socket: root on the host for whoever controls the agent. The script runs as `kora-deploy`, which already drives Docker; the agent then reads files and holds no socket. It is Docker-specific, but so is any container metric: in Step 9 the kubelet and kube-state-metrics take its place |
| **Services also probed for what they do**: readiness over HTTP, `pg_up`, Caddy's upstream health | Docker's `healthy` status alone | A probe says more precisely what a client would get, and survives Step 9 |
| **Alloy in the host's network namespace**, the containers on `kora-net` at fixed addresses | Alloy on `kora-net` | The host's network counters exist only in its own namespace. There, Alloy cannot resolve service names: the three containers get fixed addresses in `10.250.0.0/24`, a range outside Docker's own pools, in the production overlay only |
| **A `kora_monitor` role, member of `pg_monitor`** | the superuser; `kora_app` | It reads statistics and never a row, asserted by `MonitoringDatabaseRoleTest`. The role script creates it on a fresh volume and, run again by hand, on the existing one: a Flyway migration runs as `kora_migration`, which cannot create roles, and would carry a password |
| **The WAL archive watched by failure and backlog**: the last attempt failed, or segments wait on disk (`pg_ls_archive_statusdir`) | the age of the last archived segment | On a quiet database no segment is written, so nothing is archived for hours and an age-based alert would fire with nothing wrong. `pg_stat_archiver` is not among the exporter's collectors: a custom query reads it, run in the tests as `kora_monitor` |
| **Backups report the time of their last success**, a file read by Alloy | a ping to a heartbeat service | A backup that stops running is silent; a timestamp that ages is not. It needs no other account |
| **A public `/health`**, rewritten by Caddy to `/actuator/health/readiness` | probing `/` | The external probe needs an answer that means *ready*. It returns `{"status":"UP"}` or 503 and no detail; `/actuator/**` stays closed |
| **Alert rules as Prometheus rule files in the repository, tested by `promtool test rules` in CI** | rules written in Grafana's interface | A rule is code: reviewed in a diff, tested, and portable to any Prometheus-compatible store. CI also checks the routing's two files with `jq` and the agent's configuration with `alloy validate` |
| **The rules run as Grafana-managed rules, their alerts routed by Grafana's own Alertmanager** (2026-12-31) | Mimir's ruler and a hosted Alertmanager, loaded by `mimirtool alertmanager load`; importing `alertmanager.yaml` through Grafana's conversion API | A stack created now has no hosted Alertmanager: only Grafana's own. The rule files stay Prometheus files, tested by `promtool`; `mimirtool rules sync` converts them through `<GRAFANA_URL>/api/convert/`. The routing is a contact point and a notification policy, loaded through the provisioning API, generally available but deprecated without a date; its successor, `notifications.alerting.grafana.app/v1beta1`, is still in beta, and the switch is one step of the release. Importing an Alertmanager file is a preview, off by default, and routes only the rules that name it |
| **The agent's silence holds the server's other alerts back in the rules themselves**, `unless on(host)` the condition of `KoraAgentDown` | an inhibition rule | Grafana's notification policies have none. In the expression, `promtool` proves it: a test stops the agent and expects `KoraBackupNeverRecorded`, an `absent()` rule, to stay quiet |
| **Rules, routing and dashboards loaded by the release**, a job of `api-release.yml` after the approved deployment, in an environment `grafana-cloud` of its own | loading them by hand with `mimirtool` and the import page | By hand, what Grafana Cloud runs drifts from the repository: a merged rule never loaded, a change made in the interface. Loaded by the release, Grafana Cloud runs the monitoring of the release on the server, and a rolled-back release loads nothing. Its environment has no reviewer: the deployment it follows was approved |
| **Alerts to their own Discord channel**, `#kora-alerts`, critical at once, warnings grouped | the deployments' channel | An alert must not drown in release notices |
| **Both dashboards in the repository**, *Kora — Machine* and *Kora — Services*, on the same labels and thresholds as the alerts | the community's *Node Exporter Full* for the machine | A generic dashboard has some thirty panels for any server, its own variables and none of Kora's labels or thresholds; a level held to a reviewed file for its rules and not for its view drifts. The community one stays importable beside it |

## Consequences

- The VPS runs one more container, bounded at 256 MB and half a CPU, with no published port, and
  one more timer.
- `kora-net` changes subnet once: the network is recreated, the stack stopped for it, by hand —
  `kora-deploy` only runs `up`.
- The agent starts with the stack: a configuration it refuses fails `up --wait`, so the release is
  rolled back. CI validates the configuration to keep that from happening.
- Metrics leave the server for Grafana Labs. No label may carry personal data. **Logs are not sent**
  until they have been audited for PII (roadmap Step 10).
- The account opens on a 14-day trial of the paid plan, then falls back to the free tier, which
  has no time limit: nothing here relies on the trial.
- The free tier, at the time of writing, keeps metrics 14 days and caps active series at about
  10 000: collectors are allow-listed, the exporters' own runtime metrics dropped; levels 1 and 2
  are budgeted under 4 000 series, leaving room for level 3 and k6. Past the cap, the plan is
  billed or the store moves.
- Alerting depends on Grafana Cloud being up. Leaving it means changing a `remote_write` URL and
  loading the same rule files elsewhere: remote_write, PromQL and dashboard JSON are open formats.
- Two new secrets — the agent's write-only token on the server, the service account's token off
  it, which loads the routing, the rules and the dashboards with the role *Editor*, no more — and
  one new database password.

Revisit when a second server appears, when the series cap binds, or at Step 9, where the agent
becomes a DaemonSet, and the fixed addresses and the container script go away.

---

## Implementation plan

Each phase gives its goal and how it is checked. The server steps, with their commands, are
`server-setup.md` phase 11; running it is `monitoring.md`.

| Phase | Where | Goal | Checked by | Status |
|---|---|---|---|---|
| 0. Accounts | Grafana Cloud, Discord | a stack in Europe; the token `kora-alloy` (`metrics:write`); the service account `kora-dashboards` (*Editor*) and its token; a webhook on `#kora-alerts` | the webhook posts; `kora-alloy` cannot read | ☐ |
| 1. Prepare the server | repository + server | fixed addresses; `kora_monitor`; Caddy's internal metrics and `/health`; the backups' and containers' textfiles; the `alloy` service; `alloy.env`; `kora-net` recreated | `MonitoringDatabaseRoleTest`; `/health` answers `UP`; port 9180 closed from outside | ☐ |
| 2. Level 1 | repository | the host: CPU with steal, memory and pressure, disks, network, clock | `up{job="node"} == 1`; under 1 500 series | ☐ |
| 3. Level 2 | repository | containers, application readiness, PostgreSQL and its WAL archive, Caddy, backups, the agent itself | each job `up == 1`; under 4 000 series in all | ☐ |
| 4. Alerts | repository + Grafana Cloud | 24 rules, tested, and the Discord contact point and its policy, loaded by the release; the external probe `kora-health` | CI green; the release's job green; a test alert reaches `#kora-alerts` | ☐ |
| 5. Dashboards | Grafana Cloud | *Kora — Machine* and *Kora — Services*, from the repository, imported by the release | opened from a phone | ☐ |
| 6. Documentation | repository | `monitoring.md`, `server-setup.md` phase 11, the runbook, the deployment diagram | — | ☐ |
| 7. Prove every alert | server | each alert fired once, end to end (`monitoring.md` §6) | every row of the table ticked | ☐ |

Then, before the first load test against production, outside levels 1 and 2:

- **Application metrics, the minimum.** `micrometer-registry-prometheus` in place of
  `micrometer-registry-influx`, `management.server.port` on an internal port Caddy does not route,
  scraped by Alloy: JVM, HikariCP, HTTP server. Without them, a load test cannot say where the
  server gives way.
- **k6 in the same Grafana.** remote_write with a few tags; scenarios for production without
  `/test/otp`, test accounts created once and their refresh tokens reused; what the test leaves in
  the append-only ledger, the backups and the WAL archive decided beforehand; a silence for the
  test's window; a generator close to the server for capacity runs.
