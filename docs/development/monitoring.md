# Monitoring

How production is watched: what is measured, where it is read, how an alert reaches you, and how
to change any of it. The decisions are in [ADR-016](../adr/ADR-016-infrastructure-monitoring.md);
building it on the server is [server-setup.md](./server-setup.md) phase 11; acting on an alert is
[incident-response.md](./incident-response.md).

## 1. The shape

```
VPS                                                       Grafana Cloud (free tier)
├─ kora-alloy  ── remote_write, every 30 s ──────────►   ├─ metrics, 14 days
│   ├─ the host            /host/proc, /host/sys, /       ├─ 24 alert rules ─► Grafana Alerting ─► Discord #kora-alerts
│   ├─ textfiles           /var/lib/kora-metrics          ├─ dashboards: Kora — Machine, Kora — Services
│   ├─ app readiness       10.250.0.20:SERVER_PORT        └─ the external probe kora-health ─► https://<API_DOMAIN>/health
│   ├─ PostgreSQL          10.250.0.10:5432, kora_monitor
│   └─ Caddy               10.250.0.30:9180/metrics
├─ kora-backup*            writes kora-backup-<kind>.prom on success
└─ kora-container-metrics  writes kora-containers.prom every 15 s
```

| File | Is |
|---|---|
| `monitoring/alloy/config.alloy` | the agent: what it collects, how it labels it, where it sends it |
| `monitoring/alloy/postgres-queries.yaml` | the WAL archive query, run by the agent as `kora_monitor` |
| `monitoring/rules/kora-infrastructure.yaml` | the alert rules |
| `monitoring/rules/tests/` | their `promtool` tests |
| `monitoring/alerting/contact-point.json` | the Discord contact point, the webhook left as a placeholder |
| `monitoring/alerting/notification-policy.json` | the notification policy: grouping and repetition by severity |
| `monitoring/dashboards/kora-machine.json` | level 1: the machine's dashboard |
| `monitoring/dashboards/kora-services.json` | level 2: the services' dashboard |
| `deploy/kora-container-metrics.sh`, `deploy/systemd/kora-container-metrics.*` | the containers' state, written for the agent |

Every series carries `host="kora-prod"`, added when it is sent; the external probe's carry
`job="kora-health"`.

## 2. What is measured

### Level 1 — the machine

| Concern | Metrics |
|---|---|
| CPU | `node_cpu_seconds_total` by mode — `steal` is the share the hypervisor gives other tenants, `iowait` the share spent waiting on the disk; `node_load*` |
| Memory | `node_memory_*`, and pressure: `node_pressure_memory_waiting_seconds_total` |
| Disk | `node_filesystem_avail_bytes`, `node_filesystem_readonly`, `node_disk_*` |
| Network | `node_network_*` of the host's interfaces, Docker's own excluded |
| Clock | `node_timex_offset_seconds`, `node_timex_sync_status` |

### Level 2 — the services

| Service | Metrics | From |
|---|---|---|
| Containers | `kora_container_up`, `_healthy`, `_restarts`, `_started_time_seconds`, `_oom_killed`, `_memory_bytes`, `_memory_limit_bytes`, `_cpu_seconds_total`, `_oom_kills_total` | the textfile of `kora-container-metrics` |
| Application | `probe_success{job="app-readiness"}`, `probe_duration_seconds` | a probe of its readiness, without Caddy |
| PostgreSQL | `pg_up`, `pg_stat_activity_count`, `pg_settings_max_connections`, `pg_stat_database_*`, `pg_database_size_bytes`, `pg_locks_count` | the exporter, as `kora_monitor` |
| WAL archive | `pg_archiver_failing`, `pg_archiver_pending_segments`, `pg_archiver_archived_count`, `pg_archiver_failed_count` | the custom query |
| Caddy | `caddy_http_request_duration_seconds_*` by `code` and `handler`, `caddy_reverse_proxy_upstreams_healthy` | its internal site |
| Backups | `kora_backup_last_success_timestamp_seconds{kind="dump"\|"base"\|"verify"}` | the textfiles of `kora-backup` |
| From outside | `probe_success{job="kora-health"}`, `probe_ssl_earliest_cert_expiry` | Grafana Cloud's synthetic probe |
| The agent | `prometheus_remote_storage_samples_total`, `_failed_total` | itself |

**Budget**: under 4 000 active series for levels 1 and 2, of the free tier's ~10 000. *Usage* in
Grafana Cloud shows the count; `topk(10, count by (__name__) ({host="kora-prod"}))` the largest.

## 3. Reading it

- **Kora — Services**: a status row on top — the API from outside, the application, PostgreSQL,
  Caddy's upstream, the WAL archive, the containers, the age of the backups — then a section per
  service.
- **Kora — Machine**: a status row — the agent, CPU used and stolen, load per CPU, memory, root disk, clock, uptime — then CPU, memory, disk and network in detail. The community's *Node Exporter Full* (grafana.com 1860) can be imported beside it for anything it does not show.

Both open from a phone at the stack's address, behind Grafana's login. Nothing on the server
serves them.

The agent's own interface listens on the server's loopback only:

```bash
ssh -L 12345:127.0.0.1:12345 <ADMIN_USER>@<SERVER_IP>     # then http://localhost:12345
```

It shows each component, its health, and what it last scraped.

## 4. Alerts

The rules are `monitoring/rules/kora-infrastructure.yaml`; each names its procedure in
`runbook_url`. `critical` reaches `#kora-alerts` within about a minute and repeats every hour;
`warning` is grouped over five minutes and repeats every twelve hours. While the server sends
nothing, every other alert of it is held back: each rule that carries `host` ends with
`unless on(host) absent_over_time(up{host="kora-prod", job="node"}[5m])`, the condition of
`KoraAgentDown`. Grafana Alerting has no inhibition rule to do it, and in the expression
`promtool` proves it.

| Critical | Warning |
|---|---|
| `KoraAgentDown`, `KoraApiUnreachable`, `KoraAppNotReady`, `KoraPostgresDown`, `KoraWalArchiveFailing`, `KoraWalArchiveBacklog`, `KoraBackupStale`, `KoraDiskFull`, `KoraFilesystemReadOnly`, `KoraContainerDown`, `KoraContainerUnhealthy`, `KoraContainerOOM` | `KoraDiskFilling`, `KoraMemoryPressure`, `KoraCpuSteal`, `KoraClockDrift`, `KoraPgConnectionsHigh`, `KoraBackupNeverRecorded`, `KoraContainerRestarted`, `KoraContainerMemoryHigh`, `KoraContainerStateStale`, `KoraCaddy5xx`, `KoraCertExpiring`, `KoraAgentSendFailing` |

### 4.1 Changing a rule

1. Edit the rule, and its test in `monitoring/rules/tests/` — a new rule comes with a test that
   makes it fire, and one that keeps it quiet. A rule whose alert carries `host` ends with the
   `unless on(host)` clause above, and its test feeds `up{host="kora-prod", job="node"}`.
2. Run the tests, as CI does:

   ```bash
   docker run --rm -v "$PWD/monitoring/rules:/rules:ro" -w /rules --entrypoint promtool \
     prom/prometheus:v3.17.0 test rules tests/kora-infrastructure-test.yaml
   ```

3. Once merged, it reaches Grafana Cloud with the next release (§4.2). Rules, routing and
   dashboards are never edited in Grafana's interface: the next release overwrites them.

### 4.2 Loading the rules, the routing and the dashboards

The release loads them. Once *Deploy to production* is green, the job *Load the monitoring into
Grafana Cloud* of `api-release.yml`, in the environment `grafana-cloud`
([deployment.md](./deployment.md) §6):

1. sets the webhook of `#kora-alerts` into `contact-point.json`, creates or replaces the contact
   point `kora-discord` through Grafana's provisioning API, then replaces the notification policy
   with `notification-policy.json`: the webhook is never committed, and the policy is the whole
   tree of the stack;
2. prepends `namespace: kora` to the rule file — `promtool` refuses the field in the file it
   tests — and runs `mimirtool rules sync --namespaces=kora` against Grafana's conversion API,
   `<GRAFANA_URL>/api/convert/`: the rules become Grafana-managed rules in the folder `kora`,
   querying the data source `GRAFANA_PROMETHEUS_DATASOURCE_UID`; a rule removed from the
   repository is removed from Grafana, and no other folder is touched;
3. posts each file of `monitoring/dashboards/` to `/api/dashboards/db` with `overwrite`, keyed by
   its `uid`.

What Grafana Cloud runs is therefore the monitoring of the release that runs on the server: a
rolled-back release loads nothing, and the previous one's stays. A failure turns the job red and
the Discord notice into a warning; the application stays deployed. Run the workflow again on the
tag (*Actions > API release > Run workflow*) once the cause is fixed: the image is not rebuilt, the
deployment waits for its approval again, then the monitoring loads.

### 4.3 Silencing during a load test

A load test makes CPU, latency and 5xx alerts fire on purpose. Before it: *Alerting > Silences >
New silence*, on the *Grafana* Alertmanager, matcher `host="kora-prod"` and
`severity="warning"`, for the test's window and a margin. Critical alerts stay on: a test that
takes the server down must still be heard.

## 5. Changing the agent

`monitoring/alloy/` is deployed with each release: the server runs the configuration of the tag it
checked out. CI validates it (`alloy validate`: attributes, types, references); a configuration the agent refuses at start fails
`up --wait`, and the release is rolled back.

To try a change on the server before releasing it, outside usage hours, as `kora-deploy`
([server-setup.md](./server-setup.md) phase 11, *Two accounts*):

```bash
sudo -iu kora-deploy
cd /opt/kora
C="docker compose --env-file .env --env-file release.env -f docker-compose.yml -f docker-compose.prod.yml"
docker logs --tail 50 kora-alloy                       # what it refused, and why
$C up -d --force-recreate alloy                        # after changing alloy.env
exit
```

## 6. Proving every alert

An alert that has never fired is not proven. Done once after phase 11, and again after a change to
a rule; outside usage hours, each result noted below with the delay from cause to Discord. A row
with `$C` runs as `kora-deploy`, in the shell of §5; a row with `sudo`, in your own session; the
backup's textfile belongs to `kora-deploy`, so it is rewritten with `sudo -u kora-deploy`.

| Provoke | Expected | Delay | ☐ |
|---|---|---|---|
| `sudo docker stop kora-alloy`, then `sudo docker start kora-alloy` | `KoraAgentDown` alone — the rest held back — then resolved | | ☐ |
| `$C stop app`, then `$C up -d --wait app` | `KoraAppNotReady`, `KoraContainerDown`, `KoraApiUnreachable`, then resolved | | ☐ |
| `$C restart app` | `KoraContainerRestarted` | | ☐ |
| `sudo systemctl stop kora-container-metrics.timer`, then `start` | `KoraContainerStateStale`, then resolved | | ☐ |
| `fallocate -l <size> /var/tmp/fill` to under 15 % free, then `rm` | `KoraDiskFilling`, then resolved | | ☐ |
| `kora-backup-dump.prom` rewritten with a timestamp 27 h old, then `sudo systemctl start kora-backup.service` | `KoraBackupStale`, then resolved | | ☐ |
| a wrong `AWS_SECRET_ACCESS_KEY` in `walg.env`, postgres recreated, 10 min, then restored | `KoraWalArchiveFailing`, then resolved | | ☐ |

## 7. Not covered

- **The application's own metrics** — JVM, HikariCP, HTTP by route — are level 3, the next step,
  needed before load tests against production (ADR-016, *Implementation plan*).
- **Logs** stay on the server until audited for personal data (roadmap Step 10).
- **Business metrics and SLOs**: levels 3 and 4, roadmap Step 10.
