# Incident response

What to do when production misbehaves: from a symptom to a diagnosis, from a diagnosis to a
procedure. The procedures that restore data already live in [deployment.md](./deployment.md) §9
and are linked, not copied. The decisions behind them are ADR-013, ADR-014 and ADR-015.

Every command runs on the server, as `kora-deploy`, in `/opt/kora`, with:

```bash
cd /opt/kora
C="docker compose --env-file .env --env-file release.env -f docker-compose.yml -f docker-compose.prod.yml"
PSQL='psql -U "$POSTGRES_USER" -d "$POSTGRES_DB"'
```

`$C exec postgres sh -c "$PSQL"` opens a session as the superuser: the only role that may run the
corrections below. The application's role, `kora_app`, is never used by hand.

## Contents

1. [Objectives](#1-objectives)
2. [The first ten minutes](#2-the-first-ten-minutes)
3. [From a symptom to a procedure](#3-from-a-symptom-to-a-procedure)
4. [Procedures](#4-procedures)
5. [Money after an incident](#5-money-after-an-incident)
6. [Secrets](#6-secrets)
7. [After the incident](#7-after-the-incident)
8. [Exercises](#8-exercises)
9. [Not covered yet](#9-not-covered-yet)

---

## 1. Objectives

| | Target | Where it comes from |
|---|---|---|
| **RPO**, data lost at worst | about 1 minute | `archive_timeout=60` (ADR-015) |
| **RPO** without the WAL archive | up to 1 day | the nightly dump (ADR-014) |
| **Point-in-time window** | the last 7 days | 7 base backups kept |
| **RTO**, a bad release | minutes | the release workflow, by digest (§4.3) |
| **RTO**, a lost server | **not measured** | to be set by the first exercise (§8) |

The RTO of a lost server is written here once an exercise has measured it, not guessed.

---

## 2. The first ten minutes

1. **Write the time down**, in UTC. Every later decision — above all a restore target — depends
   on it.
2. **Look before acting:**

   ```bash
   $C ps                                       # every service must read healthy
   $C logs --since 30m --tail 200 app
   df -h / && docker system df
   docker inspect --format '{{json .State.Health}}' kora-app    # the last readiness probes
   curl -sS -o /dev/null -w '%{http_code}\n' https://<KORA_DOMAIN>/   # from your PC: a status, not a timeout
   ```

3. **Decide whether money is at stake.** If a payment may have been recorded wrongly, or the
   database may have lost or gained rows, **stop the application** before anything else, so
   nothing is written on top of the problem:

   ```bash
   $C stop caddy app
   ```

   A wallet that refuses requests for an hour costs less than a ledger written over a corruption.
4. **Announce it** in the Discord channel the deployments post to: what is seen, since when, and
   whether the API is stopped on purpose.
5. **Keep evidence.** Before a restart or a restore: `$C logs --no-color > /tmp/incident-<date>.log`,
   and the current volume is copied aside (§4.5 does it). A restart erases what the logs held in
   memory; a restore replaces the database.

---

## 3. From a symptom to a procedure

Most incidents start as an alert in `#kora-alerts`: its *Runbook* link opens the procedure below,
and *Kora — Services* shows what else is red ([monitoring.md](./monitoring.md)).

| Symptom | Check | Procedure |
|---|---|---|
| The API answers nothing, or 502 | `$C ps`: `app` not healthy, or restarting | [4.1](#41-the-application-is-down) |
| `postgres` not healthy | `$C logs postgres` | [4.2](#42-the-database-is-down) |
| The API broke right after a release | `head -n 1 release.env` names the new tag | [4.3](#43-a-bad-release) |
| The disk is filling up, or full | `df -h`; `pg_stat_archiver.failed_count` growing | [4.4](#44-the-disk-is-full) |
| Rows are missing, wrong or deleted; a balance that cannot be explained | a query, a customer report | [4.5](#45-data-lost-or-corrupted) |
| The server does not answer, or is gone | the Contabo panel | [4.6](#46-the-server-is-lost) |
| Something ran on the server that nobody ran | unknown processes, keys, containers, logins in `journalctl -u ssh` | [4.7](#47-the-server-is-compromised) |
| HTTPS refused, certificate expired or invalid | `$C logs caddy \| grep -i acme` | [4.8](#48-tls) |
| No OTP mail arrives: nobody can log in | `$C logs app \| grep -i mail` | [4.9](#49-mail) |
| Discord reports a failed backup or a failed restore check | the message names the step | [4.10](#410-a-backup-fails) |
| `balance_amount` differs from the ledger | §5.2's query | [5.2](#52-a-cached-balance-diverges) |
| Transactions stuck in `UNKNOWN`, holds left `ACTIVE` | §5.1's queries | [5.1](#51-what-an-incident-leaves-behind) |
| A secret has leaked, or may have | — | [6](#6-secrets) |

---

## 4. Procedures

### 4.1 The application is down

```bash
$C ps app
$C logs --tail 200 app
```

| Seen in the logs | Cause | Do |
|---|---|---|
| `OutOfMemoryError`, then a restart | heap exhausted; the JVM exits on it and Docker restarts it | note the time and the load; `docker stats kora-app`; if it repeats, raise `mem_limit` in a release |
| `Connection refused` / `HikariPool … timeout` | the database is down or saturated | [4.2](#42-the-database-is-down) |
| `APPLICATION FAILED TO START` on a property | a value of `.env` is missing or wrong | fix `.env`, then `$C up -d --wait app` |
| `Validate failed: Migrations have failed` / `Detected applied migration not resolved locally` | the image is older than the schema | deploy the release that matches the schema; never roll a migration back by hand |
| nothing, the container is running but not healthy | stuck | `$C restart app`, after copying its logs |

The application restarts by itself (`restart: unless-stopped`). A restart loop is a cause to find,
not a state to wait out.

### 4.2 The database is down

```bash
$C logs --tail 200 postgres
```

| Seen | Do |
|---|---|
| `No space left on device` | [4.4](#44-the-disk-is-full) |
| `database system was interrupted; last known up at …`, then recovery | wait: PostgreSQL replays its own WAL after a crash. Do not stop it during recovery |
| `PANIC`, `invalid page`, `could not read block` | the volume is damaged: stop everything, [4.5](#45-data-lost-or-corrupted) |
| it is fine, but the application cannot reach it | `docker network inspect kora-net`; `$C up -d --wait` |

Never delete a file under the data volume by hand — `pg_wal` above all, even when the disk is
full: those segments are the ones not archived yet.

### 4.3 A bad release

The release workflow already rolls back a release that does not become healthy within 180 s. A
release that is healthy but wrong is rolled back by hand: *Actions > API release > Run workflow*,
on the previous tag. The image is deployed again by digest, nothing is rebuilt.

If the bad release carried a migration, the previous one does not start: Flyway refuses an
application older than its schema. Fix forward with a `hotfix/` branch (`CONTRIBUTING.md`). If
the migration itself destroyed data, restore to the instant before it was applied (§4.5); the
time is in `SELECT installed_on, script FROM flyway_schema_history ORDER BY installed_rank DESC LIMIT 3`.

### 4.4 The disk is full

```bash
df -h /
docker system df
$C exec postgres sh -c "$PSQL -c 'SELECT archived_count, failed_count, last_failed_wal, last_failed_time FROM pg_stat_archiver'"
$C exec postgres du -sh /var/lib/postgresql/data/pg_wal
```

| Cause | Do |
|---|---|
| `failed_count` grows, `pg_wal` is large | the archive cannot reach B2: `$C logs postgres \| grep wal-push` for the error — the B2 key, its bucket, the certificate bundle (ADR-015), B2's status. Once fixed, PostgreSQL archives the backlog by itself and recycles the segments |
| old images | `docker image prune` — never `docker system prune --volumes` |
| the journal | `journalctl --vacuum-size=500M` |
| the data itself | a larger VPS: Contabo resizes the disk; then `df -h` again |

If PostgreSQL stopped on a full disk, free space by the rows above, then `$C up -d --wait postgres`.

### 4.5 Data lost or corrupted

1. Stop the application: `$C stop caddy app`.
2. Find the **instant before** the damage: the time noted in §2, the application's logs, the
   migration's `installed_on`, the last good `created_at` in `ledger_entries`.
3. Within the last 7 days: [deployment.md §9.2](./deployment.md#92-to-an-instant-from-the-archive).
   It copies the current volume aside before replacing it.
4. Older than 7 days, or the archive does not replay: a dump from restic, `restic snapshots` for
   the one before the damage, then [deployment.md §9.1](./deployment.md#91-after-losing-the-server-from-the-latest-dump)
   from step 2 on the same server, after moving the current volume aside the same way.
5. Before starting the application: §5.1 and §5.2 on the restored database.
6. Everything written between the target and the stop is lost. Keep the volume set aside: it
   holds those transactions, for the post-mortem (§7) to list.

### 4.6 The server is lost

1. In the Contabo panel: is it a reboot, a provider incident, a suspended account? A provider
   incident is waited out — the volume is still there — unless it lasts longer than restoring.
2. Otherwise, a new VPS: [server-setup.md](./server-setup.md) phases 1 to 4 and 10.1, then:
   - to lose about a minute: [deployment.md §9.2](./deployment.md#92-to-an-instant-from-the-archive),
     without the volume copy (there is nothing to keep) and without a `recovery_target_time`;
   - if the archive does not replay: [deployment.md §9.1](./deployment.md#91-after-losing-the-server-from-the-latest-dump).
3. Point the DNS A record at the new address (server-setup §5.1), update `VPS_HOST` and
   `VPS_SSH_KNOWN_HOSTS` in the `production` environment, then deploy the release that was
   running.
4. Re-enable the backup timers (deployment §8, step 4) and start a base backup at once.

### 4.7 The server is compromised

The server is no longer trusted: nothing found on it is restored as it is.

1. **Cut it off** without destroying it: in the Contabo panel, stop the VPS, or take its network
   away. Keep its disk: it is the evidence.
2. **Rotate every secret** (§6) — all of them, from a machine you trust. The attacker held
   `.env`, `backup.env` and `walg.env`.
3. **Check the bucket.** The B2 key could delete or overwrite: list prior versions in the bucket
   (they are kept 30 days) and restore any deleted file before the new server reads it.
4. **Choose a target before the compromise**: the first sign found in the logs, with a margin.
   The WAL archived after it was written by a machine the attacker controlled.
5. **A new VPS**, as §4.6, restored **to that target** with §9.2 — not to the end of the archive.
6. **Every session ends**: the JWT keys are new, so every access and refresh token is refused;
   customers log in again.
7. The post-mortem (§7) lists what the attacker could read: customer identities, phone numbers,
   balances, history. Whether customers or a regulator must be told is decided then, not later.

### 4.8 TLS

```bash
$C logs caddy | grep -iE 'acme|certificate|tls'
dig +short "$KORA_DOMAIN"            # must be the server's address
```

| Cause | Do |
|---|---|
| the A record no longer points at the server | fix it at Contabo; Caddy retries by itself |
| port 80 closed | `sudo ufw status`: 80 must be open, Let's Encrypt validates through it |
| Let's Encrypt rate limit after many attempts | wait for the window the error names; do not delete `caddy-data`, it holds the certificates already issued |

### 4.9 Mail

No mail, no OTP: nobody can log in or register. Sessions already open keep working until their
refresh token expires.

```bash
$C logs app | grep -iE 'mail|smtp' | tail -50
```

| Cause | Do |
|---|---|
| `535 Authentication failed` | the Brevo SMTP key was revoked or rotated: a new one in `MAIL_PASSWORD`, then `$C up -d --wait app` |
| `Connection timed out` | Brevo's status page; Contabo blocking the outbound `MAIL_SMTP_PORT` |
| mails sent but not received | Brevo's logs: a bounce, a blocked sender, the domain's authentication (`MAIL_FROM` must be on the domain Brevo authenticated) |

There is no fallback relay: while Brevo is down, logins wait.

### 4.10 A backup fails

The Discord message names the step. The production database is not at risk; its protection is.

| Message | Do |
|---|---|
| `pg_dump failed`, `restic could not store the dump` | `journalctl -u kora-backup -n 100`; then `sudo systemctl start kora-backup.service` |
| `the base backup failed` | `journalctl -u kora-backup-base -n 100`; then `sudo systemctl start kora-backup-base.service` |
| `failed its integrity check`, `does not restore`, `unbalanced transaction(s)` | **an incident in itself**: the backups cannot be trusted. Take a dump and a base backup now, then run the check again: `sudo systemctl start kora-backup-verify.service`. An unbalanced transaction in a restore means the production ledger is unbalanced too: §5.3 |
| no message at all on a Sunday | the timer did not run: `systemctl list-timers 'kora-*'` |

---

## 5. Money after an incident

To run before the application serves again, after any crash, restore or failed release.

### 5.1 What an incident leaves behind

A crash between TX-1 and TX-2 leaves a transaction `INITIALIZED`; a provider timeout leaves it
`UNKNOWN`; a cash-out's hold stays `ACTIVE` in both (CLAUDE.md §9).

```sql
SELECT state, count(*) FROM transactions
 WHERE state IN ('INITIALIZED', 'UNKNOWN') AND created_at < now() - interval '5 minutes'
 GROUP BY state;

SELECT h.transaction_id, h.account_id, h.amount, h.currency, h.created_at, t.state
  FROM funds_holds h JOIN transactions t ON t.id = h.transaction_id
 WHERE h.status = 'ACTIVE' AND h.created_at < now() - interval '5 minutes'
 ORDER BY h.created_at;
```

Kora has no procedure yet to resolve them: reconciliation is roadmap Step 6. **Do not change
their state or a hold's status by hand.** List them in the post-mortem, with the provider
reference from `trx_state_historics.provider_ref` and `authorization_records`, to settle with the
provider. A hold left `ACTIVE` keeps its amount out of the customer's available balance; that is
the safe side.

### 5.2 A cached balance diverges

The ledger is the truth; `accounts.balance_amount` is a cache (ADR-001). Float accounts keep a
zero balance by design and are left out.

```sql
SELECT a.id, a.balance_amount AS cached, coalesce(l.balance, 0) AS ledger
  FROM accounts a
  LEFT JOIN (SELECT account_id,
                    sum(CASE WHEN type = 'CREDIT' THEN amount ELSE -amount END) AS balance
               FROM ledger_entries GROUP BY account_id) l ON l.account_id = a.id
 WHERE a.resource_type = 'CUSTOMER_ACCOUNT'
   AND a.balance_amount <> coalesce(l.balance, 0);
```

An empty result is the normal state. Otherwise, with the application stopped, as the superuser,
in one transaction, and each corrected account written in the post-mortem:

```sql
BEGIN;
UPDATE accounts a
   SET balance_amount = l.balance, updated_at = now(), version = a.version + 1
  FROM (SELECT account_id,
               sum(CASE WHEN type = 'CREDIT' THEN amount ELSE -amount END) AS balance
          FROM ledger_entries GROUP BY account_id) l
 WHERE l.account_id = a.id AND a.id = :account_id;
-- check the row, then
COMMIT;
```

This is the only case where `balance_amount` is written without a ledger entry. The ledger is
never corrected this way: it is append-only, and the database refuses an `UPDATE` on it.

### 5.3 The ledger does not balance

```sql
SELECT transaction_id, currency,
       sum(CASE WHEN type = 'DEBIT'  THEN amount ELSE 0 END) AS debits,
       sum(CASE WHEN type = 'CREDIT' THEN amount ELSE 0 END) AS credits
  FROM ledger_entries GROUP BY transaction_id, currency
HAVING sum(CASE WHEN type = 'DEBIT' THEN amount ELSE 0 END)
    <> sum(CASE WHEN type = 'CREDIT' THEN amount ELSE 0 END);
```

The domain refuses to write an unbalanced transaction, so a result here means rows were lost or
written outside the application. Keep the application stopped; it is §4.5, to the instant before
the first unbalanced entry's `created_at`.

---

## 6. Secrets

Rotate one when it may have been read by someone who should not have; rotate all of them after
§4.7. The new value is also written to the password manager, at once.

| Secret | Where | Rotate | Effect |
|---|---|---|---|
| `JWT_ACCESS_SECRET`, `JWT_REFRESH_SECRET` | `.env` | `openssl rand -base64 48`, each, different; `$C up -d --wait app` | every token is refused: every customer logs in again |
| `POSTGRES_APP_PASSWORD`, `POSTGRES_MIGRATION_PASSWORD`, `POSTGRES_PASSWORD` | `.env` | `ALTER ROLE <role> PASSWORD '<new>'` as the superuser, then `.env`, then `$C up -d --wait app` | a restart of the application; the init script reads `.env` only on a new volume |
| `MAIL_PASSWORD` | `.env` | a new SMTP key at Brevo, the old one revoked | a restart of the application |
| B2 application key | `backup.env`, `walg.env` | a new key restricted to the bucket, then the old one deleted at Backblaze; `sudo systemctl start kora-backup.service` to check | none, if both files are updated before the old key goes |
| `RESTIC_PASSWORD` | `backup.env` | `restic key add`, then `restic key remove` of the old one | the repository's data stays as it is; only the key that opens it changes |
| `WALG_LIBSODIUM_KEY` | `walg.env` | new key in `walg.env`, `$C up -d --wait postgres`, a base backup at once | **the old key still reads everything archived before**: keep it in the password manager for 7 days, until the last base backup made with it has expired |
| The CI's SSH key | `authorized_keys` of `kora-deploy`; `VPS_SSH_PRIVATE_KEY` | a new pair (server-setup §6.1), the `authorized_keys` line replaced, the GitHub secret replaced | the next deployment uses the new one |
| Discord webhooks | `backup.env`; the `discord` environment | delete the webhook in Discord, create one, replace both | none |
| `POSTGRES_MONITOR_PASSWORD` | `.env` | `ALTER ROLE kora_monitor PASSWORD '<new>'` as the superuser, then `.env`, then `$C up -d --wait alloy` | the database's metrics stop for the time it takes |
| `GRAFANA_CLOUD_TOKEN` (`kora-alloy`) | `alloy.env` | a new token on the access policy, `alloy.env`, `$C up -d --wait alloy`, then the old token deleted | none, if the old token is deleted last |
| `kora-dashboards` token (`GRAFANA_PROVISIONING_TOKEN`), the `#kora-alerts` webhook | the `grafana-cloud` environment | a new token or webhook, the secret replaced, the old one deleted; run the release workflow again on the live tag to reload the routing | none: what Grafana Cloud already holds keeps running |

To end every session without changing the keys — after a single account was compromised, for
instance — revoke the refresh tokens; access tokens still live up to 15 minutes:

```sql
UPDATE refresh_tokens SET revoked_at = now() WHERE revoked_at IS NULL;          -- everyone
UPDATE refresh_tokens SET revoked_at = now() WHERE revoked_at IS NULL AND user_id = :user_id;
```

---

## 7. After the incident

Within a week, a post-mortem under `docs/incidents/<yyyy-mm-dd>-<short-name>.md`, blameless:

```markdown
# <yyyy-mm-dd> — <what happened, in one line>

| | |
|---|---|
| Detected | <UTC time>, by <whom or what> |
| Resolved | <UTC time> |
| Customer impact | <what customers could not do, for how long> |
| Data lost | <none, or the window between the restore target and the stop> |

## Timeline
<UTC time — what was seen, what was done>

## Cause
<the cause, then what let it happen>

## Money
- Transactions left `INITIALIZED` or `UNKNOWN`: <ids, provider references, how settled>
- Holds left `ACTIVE`: <ids>
- Cached balances corrected (§5.2): <account ids, before, after>
- Transactions lost by a restore: <from the volume kept aside>

## What changes
- [ ] <action, owner, issue>
```

An action that would have shortened the incident is worth more than one that explains it. If a
procedure of this document was wrong or missing, the post-mortem's first action is to fix it.

---

## 8. Exercises

The weekly check proves the backups restore. It does not prove the server can be rebuilt, or how
long it takes.

| Exercise | How often | Proves |
|---|---|---|
| A whole server, from a new VPS to the API answering, following §4.6 | every six months, and after any change to `server-setup.md` | the procedure and the **RTO** of §1 |
| §9.2 to a chosen instant, on a throwaway VPS | every six months | that a target is honoured, not only the end of the archive |
| A rotation of the JWT keys and of the B2 key | once a year | §6 |

Each exercise is logged in a post-mortem-shaped file, with what was slow or wrong, and §1 is
updated with the time measured.

---

## 9. Not covered yet

- **Detection inside the application.** The machine and each service are watched (ADR-016); the
  application's own metrics — JVM, connection pool, latency by route — and the business ones are
  not yet: a slow payment path is seen only as Caddy's latency.
- **Resolving stuck transactions and holds** (§5.1): reconciliation, roadmap Step 6.
- **On-call.** One maintainer; nobody else holds the server's access or the password manager.
- **Losing the password manager** together with the server: the backups are then unreadable,
  by design. A sealed second copy of the four keys — `RESTIC_PASSWORD`, `WALG_LIBSODIUM_KEY`,
  the B2 account, the server's admin access — kept elsewhere, closes it.
