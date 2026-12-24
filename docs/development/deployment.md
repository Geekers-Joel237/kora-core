# Deployment

How Kora runs on a server: the image, the stack, the server's `.env`, and how to operate it. The
decisions are in [ADR-012](../adr/ADR-012-production-image.md); the Compose topology in
[ADR-006](../adr/ADR-006-compose-topology.md).

## 1. The image

```bash
docker build -t kora-core:local .
```

| Stage | Base | Does |
|---|---|---|
| `build` | `eclipse-temurin` 21 JDK, by digest | resolves the dependencies in their own layer, builds the jar, extracts its layers, compiles the health-check probe |
| runtime | `gcr.io/distroless/java21-debian13:nonroot`, by digest | runs `java -jar kora-core.jar` as `nonroot`, heap at 75 % of the container's memory, exits on `OutOfMemoryError` |

Layers, from the least to the most often changed: dependencies (71 MB), Spring Boot's loader,
snapshot dependencies, Kora's code (475 KB). `.dockerignore` lets in only what the build reads.

The image's `HEALTHCHECK` runs `/app/healthcheck/HealthCheck` against
`/actuator/health/readiness`; the `prod` profile turns the probes on.

## 2. The stack

```bash
docker compose -f docker-compose.yml -f docker-compose.prod.yml up -d --wait
```

| Service | Published | Notes |
|---|---|---|
| `postgres` | nothing | reached on the `kora` network as `postgres`, at `10.250.0.10` |
| `app` | nothing | `KORA_IMAGE`; only the variables it reads, never the whole `.env`; read-only root, `/tmp` in memory, no capability, 1.5 GB; at `10.250.0.20` |
| `caddy` | 80, 443/tcp, 443/udp | TLS from Let's Encrypt for `KORA_DOMAIN`; HSTS; `/health` answers readiness, `/actuator/**` and `/test/**` 404; its metrics on `:9180`, unpublished; at `10.250.0.30` |
| `alloy` | nothing | the monitoring agent, in the host's network namespace, its interface on loopback; reads the host read-only, sends to Grafana Cloud; 256 MB, half a CPU ([monitoring.md](./monitoring.md)) |

Start order is enforced: `app` waits for a healthy `postgres`, `caddy` for a healthy `app`. The
addresses on `kora-net` are fixed so that the agent can reach each container (ADR-016).

## 3. The server's `.env`

The same keys as `.env.example`, with production values. Beyond the secrets:

| Key | Value on the server |
|---|---|
| `KORA_IMAGE` | the image to run, by tag or digest — never `latest` |
| `KORA_DOMAIN` | the API's public name; its DNS A record must point at the server before the first start |
| `MAIL_HOST`, `MAIL_SMTP_PORT`, `MAIL_FROM`, `MAIL_USERNAME`, `MAIL_PASSWORD` | the real SMTP relay |
| `COMPOSE_PROFILES` | empty |

`DB_HOST` and `DB_PORT` are set by the Compose file for the application; the server's values
are not read.

## 4. Operating it

```bash
C="docker compose -f docker-compose.yml -f docker-compose.prod.yml"
$C ps                                  # every service must read healthy
$C logs -f app                         # Caddy logs JSON on stdout
$C exec postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB"
$C up -d --wait app                    # after changing KORA_IMAGE: roll the application
```

On `SIGTERM` the application drains its requests, then closes its pool; the stop grace period
is 45 s. While it restarts, Caddy holds a request up to 10 s for it to come back.

## 5. Checked on a workstation

On 2026-12-05 the whole stack ran locally under a separate project name, with
`KORA_DOMAIN=localhost`: healthy in 60 s, eight migrations applied as `kora_migration`, the API
answering through Caddy over HTTPS, `/actuator/**` and `/test/**` refused, the application at
380 MB, a clean graceful shutdown, one failed request out of forty during a full restart.

## 6. Continuous deployment

A release of the API is a tag `api/vX.Y.Z` on `main`. Pushing it runs
`.github/workflows/api-release.yml`:

| Job | Does | Fails when |
|---|---|---|
| **Build, scan and publish** | checks the tag is `api/vMAJOR.MINOR.PATCH` on a commit of `main`; builds the image; scans it with Trivy; publishes `ghcr.io/geekers-joel237/kora-core:api-vX.Y.Z` with its SBOM; attests its build provenance, signed through Sigstore | the tag is malformed or off `main`; a fixable HIGH or CRITICAL vulnerability |
| **Deploy to production** | waits for an approval in the `production` environment, then calls the server over SSH with the tag and the image **digest** | the server refuses, or the release does not become healthy |
| **Load the monitoring into Grafana Cloud** | once the deployment is green, in the environment `grafana-cloud`: syncs the alert rules of `monitoring/rules/` into the namespace `kora`, loads `monitoring/alertmanager.yaml` with the Discord webhook substituted, imports `monitoring/dashboards/*.json` over Grafana's API ([monitoring.md](./monitoring.md) §4.2) | a secret is missing; Grafana Cloud refuses the rules, the routing or a dashboard |
| **Discord notification** | posts the outcome, and a warning when the release is deployed but its monitoring not loaded | — |

Verify an image's provenance before trusting it:

```bash
gh attestation verify oci://ghcr.io/geekers-joel237/kora-core:api-vX.Y.Z --repo Geekers-Joel237/kora-core
```

**On the server**, the CI's key runs one thing only: `kora-deploy`
(`deploy/kora-deploy.sh`), set as the key's forced command. It refuses anything but
`deploy api/vX.Y.Z sha256:<digest>`, checks out the release tag in `/opt/kora` — so the Compose
files and the Caddyfile are those of the release — writes the image by digest to `release.env`,
pulls it, and starts the stack with `--wait`. If the release is not healthy within 180 s, it
checks out the previous release and starts it again.

**Releasing**, following `CONTRIBUTING.md` §3:

```bash
git checkout -b release/api-v0.4 develop     # bump `version` in build.gradle, fixes only
# pull request into main, then into develop
git checkout main && git pull
git tag -a api/v0.4.0 -m "api v0.4.0" && git push origin api/v0.4.0
```

**Rolling back** to an earlier release: *Actions > API release > Run workflow*, on its tag. The
existing image is deployed again by digest; nothing is rebuilt. A rollback across a database
migration does not work: Flyway refuses to start an application older than its schema.
Migrations are additive (expand, then contract in a later release), so a release that adds one
is fixed forward.

## 7. Preparing the server, once

The full sequence, from a new VPS to the first deployment, is the tracking sheet
[server-setup.md](./server-setup.md). This section keeps what is specific to Kora.

On the VPS, as root:

```bash
# Docker Engine and the Compose plugin, from Docker's apt repository
adduser --disabled-password --gecos "" kora-deploy
usermod -aG docker kora-deploy
install -d -o kora-deploy -g kora-deploy -m 750 /opt/kora
sudo -u kora-deploy git clone https://github.com/Geekers-Joel237/kora-core.git /opt/kora
install -o root -g root -m 755 /opt/kora/deploy/kora-deploy.sh /usr/local/bin/kora-deploy
# /opt/kora/.env: the production values (§3), mode 600, owned by kora-deploy
ufw default deny incoming && ufw allow 22/tcp && ufw allow 80/tcp && ufw allow 443 && ufw enable
```

Membership of `docker` is root-equivalent: that is why the key can run nothing but
`kora-deploy`. Generate a key pair for the CI, and authorise its public half for `kora-deploy`
alone, in `/home/kora-deploy/.ssh/authorized_keys`:

```
command="/usr/local/bin/kora-deploy",restrict ssh-ed25519 AAAA... kora-ci
```

`restrict` turns off port, agent and X11 forwarding and the terminal. `kora-deploy` is installed
outside the clone, owned by root: a release cannot change the script that deploys it. Reinstall
it by hand when `deploy/kora-deploy.sh` changes.

**On GitHub**, an environment `production` (*Settings > Environments*):

| Setting | Value |
|---|---|
| Required reviewers | the maintainer — every deployment waits for an approval |
| Deployment branches and tags | tags `api/v*` only |
| Secrets | `VPS_HOST`; `VPS_SSH_USER` (`kora-deploy`); `VPS_SSH_PORT`, if not 22; `VPS_SSH_PRIVATE_KEY`; `VPS_SSH_KNOWN_HOSTS`, the output of `ssh-keyscan -t ed25519 <host>` checked against the server's own fingerprint |

And an environment `grafana-cloud`, with no reviewer — its job runs only after the approved
deployment succeeded:

| Setting | Value |
|---|---|
| Required reviewers | none |
| Deployment branches and tags | tags `api/v*` only |
| Secrets | `GRAFANA_CLOUD_PROMETHEUS_URL` and `GRAFANA_CLOUD_PROMETHEUS_USER`, the stack's Prometheus address, without `/api/prom/push`, and its user id; `GRAFANA_CLOUD_ALERTMANAGER_URL` and `GRAFANA_CLOUD_ALERTMANAGER_USER`; `GRAFANA_CLOUD_RULES_TOKEN`, the `kora-rules` token; `DISCORD_ALERTS_WEBHOOK_URL`, the webhook of `#kora-alerts`; `GRAFANA_URL`, `https://<stack>.grafana.net`; `GRAFANA_DASHBOARDS_TOKEN`, the token of the service account `kora-dashboards` |

After the first release, set the package `kora-core` to **public** (*Packages > kora-core >
Package settings*): the server pulls it without credentials.

## 8. Backups

Two kinds of backup, which fail in different ways (ADR-014, ADR-015):

- **Continuous WAL archiving, through WAL-G.** PostgreSQL hands every WAL segment to
  `wal-g wal-push` as soon as it is full, or after 60 s at most (`archive_timeout`): compressed,
  encrypted with libsodium on the server, sent to Backblaze B2 under `kora-wal`. Replayed over a
  nightly base backup, the segments bring the database back to any instant of the last seven
  days, losing about a minute at worst. `docker-compose.prod.yml` sets the archiving up; the
  binary is installed on the host and mounted read-only.
- **A nightly logical dump, through restic.** It restores into any PostgreSQL version and does
  not depend on the archive chain; it keeps a year of history.

`deploy/kora-backup.sh`, run by systemd timers as `kora-deploy`:

| Timer | When | Does |
|---|---|---|
| `kora-backup-base.timer` | every night, 01:30 | `wal-g backup-push` inside the PostgreSQL container: the base backup the archived WAL is replayed over. Keeps the last 7, and the WAL they need |
| `kora-backup.timer` | every night, 02:30 | `pg_dump` from the PostgreSQL container into a temporary file, then into **restic**: encrypted with AES-256 on the server, deduplicated, sent to Backblaze B2. Keeps 7 daily, 4 weekly, 12 monthly backups |
| `kora-backup-verify.timer` | every Sunday, 04:00 | `restic check` on 5 % of the data; restores the latest dump into a throwaway PostgreSQL, the production image with its data in memory; then the latest base backup into another, replaying every archived segment, with `archive_mode=off` so it never writes to the archive. Fails unless, in both, migrations are recorded and **every transaction of the ledger balances**, debits equal to credits per currency. The result names the latest ledger entry the replay reached |

A failure, and the weekly result, are posted to Discord when `DISCORD_WEBHOOK_URL` is set in
`backup.env`. `systemctl list-timers 'kora-*'` and `journalctl -u kora-backup` show the rest.

The dump goes through a file, not a pipe: a `pg_dump` that fails half-way would otherwise leave
restic storing a truncated backup as a success. Nothing is sent unless `pg_dump` finished.

`pg_stat_archiver` shows whether archiving keeps up: a growing `failed_count` means segments are
piling up on the server's disk.

**Setting it up**, once:

1. On Backblaze, a private bucket and an **application key restricted to that bucket**. In the
   bucket's lifecycle settings, keep prior versions for 30 days: a deletion from the server
   stays recoverable.
2. `/opt/kora/backup.env` from `deploy/backup.env.example`, mode 600, owned by `kora-deploy`.
   **Store `RESTIC_PASSWORD` in a password manager too**: the backups are unreadable without it,
   and it is lost with the server.
3. WAL-G and `/opt/kora/walg.env`: `server-setup.md`, phase 10. **Store `WALG_LIBSODIUM_KEY` in
   the password manager too.**
4. As root:

   ```bash
   install -o root -g root -m 755 /opt/kora/deploy/kora-backup.sh /usr/local/bin/kora-backup
   install -m 644 /opt/kora/deploy/systemd/kora-backup*.{service,timer} /etc/systemd/system/
   sudo -u kora-deploy kora-backup init
   systemctl daemon-reload
   systemctl enable --now kora-backup-base.timer kora-backup.timer kora-backup-verify.timer
   systemctl start kora-backup-base.service kora-backup.service && systemctl start kora-backup-verify.service
   ```

   The last line proves the chain at once rather than on the first night.

## 9. Restoring

Which restore an incident calls for, and what to check before serving again, is in
[incident-response.md](./incident-response.md).

### 9.1 After losing the server, from the latest dump

The simplest path, and the one that does not depend on the archive. To lose less than a day,
follow §9.2 on the new server instead.

1. Prepare a new server (§7). Restore `/opt/kora/.env`, `/opt/kora/backup.env` and
   `/opt/kora/walg.env` from the password manager, and install WAL-G (`server-setup.md` §10.1).
2. Start PostgreSQL alone, on a fresh volume: its init script creates `kora_migration` and
   `kora_app` from `.env`.

   ```bash
   C="docker compose --env-file .env --env-file release.env -f docker-compose.yml -f docker-compose.prod.yml"
   echo "KORA_IMAGE=unused" > release.env
   $C up -d --wait postgres
   ```

3. Restore the latest backup — or `restic snapshots` and an earlier ID — **keeping owners and
   privileges**: they are what keeps `kora_app` from updating or deleting a ledger entry.

   ```bash
   docker run --rm -i --env-file backup.env restic/restic:0.20.0 \
     dump --host kora --tag postgres latest kora.dump > /tmp/kora.dump
   $C exec -T postgres sh -c 'exec pg_restore --username="$POSTGRES_USER" --dbname="$POSTGRES_DB" --exit-on-error' < /tmp/kora.dump
   rm /tmp/kora.dump
   ```

4. Deploy the release that was running: *Actions > API release > Run workflow*, on its tag.

Checked on 2026-12-06 against a dump of the development database restored into a fresh
PostgreSQL initialised by the production role script: `ledger_entries` owned by
`kora_migration`, `kora_app` holding only `INSERT` and `SELECT` on it, the append-only trigger in
place, eight migrations recorded.

### 9.2 To an instant, from the archive

After a deletion, a corruption or a bad release, back to just before it — or, with no target, to
the last archived segment. The database is replaced: what was written after the target is lost,
so the current volume is kept aside first.

```bash
cd /opt/kora
C="docker compose --env-file .env --env-file release.env -f docker-compose.yml -f docker-compose.prod.yml"
$C stop caddy app postgres
docker run --rm -v kora_postgres-data:/from -v kora_postgres-data-before-restore:/to debian:trixie-slim cp -a /from/. /to/
$C run --rm -T --no-deps --entrypoint sh postgres -c '
  rm -rf "$PGDATA"/* &&
  wal-g backup-fetch "$PGDATA" LATEST &&
  touch "$PGDATA/recovery.signal" &&
  cat >> "$PGDATA/postgresql.auto.conf" &&
  chown -R postgres:postgres "$PGDATA"' <<'EOF'
restore_command = 'wal-g wal-fetch %f %p'
recovery_target_time = '2026-12-06 14:05:00+00'
recovery_target_action = 'promote'
EOF
$C up -d postgres
$C logs -f postgres     # until "archive recovery complete"; Ctrl+C
```

- `LATEST` is the newest base backup; for a target older than it, `wal-g backup-list` names the
  one to take instead — the last one finished before the target.
- Without the `recovery_target_time` line, the replay goes to the end of the archive.
- The volume name is the Compose project's, `kora_` from `/opt/kora`; `docker volume ls` shows it.

Then check the ledger, remove the recovery settings, take a base backup at once — the database
now lives on a new timeline — and start the rest:

```bash
$C exec -T postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "SELECT max(created_at) FROM ledger_entries" -c "ALTER SYSTEM RESET restore_command" -c "ALTER SYSTEM RESET recovery_target_time" -c "ALTER SYSTEM RESET recovery_target_action"'
sudo systemctl start kora-backup-base.service
$C up -d --wait
```

Once the restored database is trusted, `docker volume rm kora_postgres-data-before-restore`.

## 10. Not done yet

- Zero-downtime deployment: one instance means about one failed request during a restart.
- `harden-runner` blocks every job's egress but the deploy job's, still in audit: its one destination is the server's address, which this public repository does not name, and it runs no third-party code.
