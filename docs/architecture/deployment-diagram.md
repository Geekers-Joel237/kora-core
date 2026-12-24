# KORA Core — production deployment

Where KORA Core runs and how a release reaches it: one VPS, three containers, an image built and
signed by CI, two kinds of backup to Backblaze B2. Every box names a file, a service or a
setting that exists in this repository; when they change, these diagrams change with them.
The decisions behind them are ADR-006, ADR-012, ADR-013, ADR-014 and ADR-015; the procedures are
in [deployment.md](../development/deployment.md) and [server-setup.md](../development/server-setup.md).

## Contents

1. [Runtime topology](#1-runtime-topology)
2. [From a tag to production](#2-from-a-tag-to-production)
3. [Backups and their check](#3-backups-and-their-check)
4. [Reading the diagrams](#4-reading-the-diagrams)

---

## 1. Runtime topology

What answers a request, and what the server talks to. Only Caddy publishes a port; the
application and the database are reached on the `kora-net` bridge by their service names, and
at fixed addresses by the monitoring agent, which runs in the host's network (ADR-016).

```mermaid
flowchart LR
    client(["Mobile client"])
    ci(["GitHub Actions<br/>deploy job"])
    admin(["Maintainer"])

    subgraph vps["Contabo VPS — Ubuntu 24.04"]
        direction LR
        ufw{{"ufw<br/>22 · 80 · 443 in, all else denied"}}

        subgraph host["Host"]
            deploy["kora-deploy<br/>forced SSH command<br/>/usr/local/bin/kora-deploy"]
            timers["systemd timers<br/>kora-backup*.timer"]
            cstate["kora-container-metrics.timer<br/>every 15 s: docker inspect · cgroup"]
            textfiles[/"/var/lib/kora-metrics<br/>backups' last success · containers' state"/]
            walg_bin[/"wal-g binary<br/>/usr/local/bin/wal-g"/]
            files[/"/opt/kora<br/>release tag checkout · .env · release.env<br/>backup.env · walg.env · alloy.env"/]
        end

        subgraph docker["Docker — project kora, network kora-net"]
            direction LR
            caddy["kora-caddy · 10.250.0.30<br/>caddy:2.11.9-alpine<br/>TLS · HSTS · /health · /actuator/** and /test/** → 404<br/>metrics on :9180, unpublished"]
            app["kora-app · 10.250.0.20<br/>ghcr.io/.../kora-core by digest<br/>distroless, nonroot, read-only, 1.5 GB<br/>profile prod · :SERVER_PORT"]
            pg[("kora-postgres · 10.250.0.10<br/>postgres:17.7-trixie<br/>roles kora_migration · kora_app · kora_monitor<br/>archive_mode=on")]
        end

        alloy["kora-alloy<br/>grafana/alloy, host network<br/>reads /proc · /sys · / read-only<br/>256 MB · 0.5 CPU, no port"]

        vol_pg[("volume<br/>postgres-data")]
        vol_caddy[("volumes<br/>caddy-data · caddy-config")]
    end

    le(["Let's Encrypt"])
    brevo(["Brevo<br/>SMTP relay"])
    ghcr(["GHCR<br/>public package kora-core"])
    b2(["Backblaze B2<br/>kora-wal · restic repository"])
    discord(["Discord"])
    gcloud(["Grafana Cloud<br/>metrics · 24 alert rules · dashboards<br/>external probe of /health"])

    client -- "HTTPS 443 · HTTP/3" --> ufw --> caddy
    caddy -- "reverse_proxy app:SERVER_PORT<br/>holds 10 s while app restarts" --> app
    app -- "JDBC as kora_app<br/>Flyway as kora_migration" --> pg
    app -- "SMTP: OTP mails" --> brevo
    caddy -. "ACME certificates" .-> le
    caddy --- vol_caddy
    pg --- vol_pg

    ci -- "SSH 22, key restricted to<br/>deploy api/vX.Y.Z sha256:…" --> ufw --> deploy
    admin -- "SSH 22, keys only, no root" --> ufw
    deploy -- "git checkout tag · docker compose up --wait" --> docker
    deploy -. "docker pull by digest" .-> ghcr
    deploy --- files

    pg -- "wal-g wal-push, ≤ 60 s" --> b2
    walg_bin -. "mounted read-only" .-> pg
    timers -- "base backup · pg_dump to restic · weekly restore check" --> b2
    timers -. "failures and weekly result" .-> discord

    timers -- "last success" --> textfiles
    cstate --> textfiles
    textfiles -. "read-only" .-> alloy
    alloy -- "readiness probe" --> app
    alloy -- "pg_monitor statistics" --> pg
    alloy -- ":9180/metrics" --> caddy
    alloy -- "remote_write, every 30 s" --> gcloud
    gcloud -. "probe every 2 min" .-> ufw
    gcloud -- "alerts" --> discord
```

Start order is enforced by health checks: `app` waits for a healthy `postgres`, `caddy` for a
healthy `app`. `kora-app` receives only the variables it reads, never the whole `.env`.

---

## 2. From a tag to production

A release is a tag `api/vX.Y.Z` on `main` (`.github/workflows/api-release.yml`). Nothing reaches
the server without an approval in the `production` environment, and the server deploys an image
by digest, never by tag.

```mermaid
sequenceDiagram
    autonumber
    actor M as Maintainer
    participant GH as GitHub (main)
    participant BLD as Job: build, scan, publish
    participant REG as GHCR
    participant ENV as Environment production
    participant DEP as Job: deploy
    participant SRV as kora-deploy on the VPS
    participant DC as Docker Compose
    participant DSC as Discord

    M->>GH: git push tag api/vX.Y.Z
    GH->>BLD: api-release.yml
    BLD->>BLD: tag is api/vMAJOR.MINOR.PATCH on a commit of main
    BLD->>BLD: docker build, Trivy scan (fixable HIGH or CRITICAL fails)
    BLD->>REG: push kora-core:api-vX.Y.Z + SBOM
    BLD->>REG: build provenance attestation, signed through Sigstore
    BLD->>ENV: request deployment
    ENV-->>M: approval required
    M->>ENV: approve
    ENV->>DEP: secrets VPS_HOST, VPS_SSH_*
    DEP->>SRV: ssh: deploy api/vX.Y.Z sha256:digest
    SRV->>SRV: refuse anything else
    SRV->>SRV: git checkout api/vX.Y.Z in /opt/kora
    SRV->>SRV: write KORA_IMAGE=…@sha256:digest to release.env
    SRV->>REG: docker pull by digest
    SRV->>DC: up -d --wait
    alt healthy within 180 s
        DC-->>SRV: postgres, app, caddy healthy
        SRV-->>DEP: deployed
    else not healthy
        SRV->>SRV: checkout previous release, up -d --wait
        SRV-->>DEP: failed, previous release running
    end
    DEP->>DSC: outcome
```

A rollback is the same workflow run by hand on an earlier tag: the existing image is deployed
again by digest, nothing is rebuilt. It does not cross a migration — Flyway refuses an
application older than its schema — so a release that adds one is fixed forward.

---

## 3. Backups and their check

Two backups that fail in different ways, and a weekly proof that both restore into a balanced
ledger. Everything leaves the server already encrypted.

```mermaid
flowchart LR
    pg[("kora-postgres")]

    subgraph cont["Continuous — ADR-015"]
        wal["archive_command<br/>wal-g wal-push %p<br/>archive_timeout=60"]
    end

    subgraph nightly["Nightly — systemd timers, as kora-deploy"]
        base["01:30 kora-backup-base<br/>wal-g backup-push<br/>keeps 7"]
        dump["02:30 kora-backup<br/>pg_dump to a file, then restic<br/>7 daily · 4 weekly · 12 monthly"]
    end

    subgraph weekly["Sunday 04:00 — kora-backup-verify"]
        chk["restic check, 5 % of the data"]
        r1["restore latest dump<br/>into a throwaway PostgreSQL"]
        r2["latest base backup + every archived WAL<br/>into another, archive_mode=off"]
        ok{"migrations recorded<br/>and every transaction balances?"}
    end

    subgraph b2["Backblaze B2 — bucket-restricted key, prior versions kept 30 days"]
        b2wal[("kora-wal<br/>libsodium")]
        b2restic[("restic repository<br/>AES-256, deduplicated")]
    end

    discord(["Discord"])

    pg --> wal --> b2wal
    pg --> base --> b2wal
    pg --> dump --> b2restic
    b2restic --> chk --> r1 --> ok
    b2wal --> r2 --> ok
    ok -- "result, latest ledger entry reached" --> discord
    nightly -. "on failure" .-> discord
```

The WAL archive brings the database back to any instant of the last seven days, losing about a
minute; the dump restores into any PostgreSQL version and keeps a year. `RESTIC_PASSWORD` and
`WALG_LIBSODIUM_KEY` live in a password manager too: without them the backups are unreadable.

---

## 4. Reading the diagrams

| Shape | Means |
|---|---|
| Rounded box | outside the server: a person, GitHub, a SaaS |
| Rectangle | a process or a container |
| Cylinder | state that survives a restart: a volume, a database, a bucket |
| Slanted box | a file or a binary on the host |
| Solid arrow | a call made on every request, release or backup |
| Dotted arrow | occasional or supporting: a pull, a certificate renewal, a notification |

Not drawn, because it does not exist yet: a second instance, zero-downtime deployment, a
monitoring stack. One instance means about one failed request during a restart.
