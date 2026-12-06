# ADR-014 — Nightly Encrypted Backups, Checked by Restoring Them

**Date**: 2026-12-06
**Status**: Accepted; its deferral of WAL-G is closed by ADR-015
**Authors**: Kora Core Engineering — Ivan Joël Tchatchoua Bayon
**Related**: ADR-001 — Immutable ledger · ADR-012 — The server stack ·
`docs/development/deployment.md` §8, §9

---

## Context

The ledger lives in one PostgreSQL volume, on one VPS. Losing the server, the volume, or the
provider's account would lose every customer balance. The project pays for no storage.

## Decisions

| Decision | Rejected alternative | Why |
|---|---|---|
| **A nightly `pg_dump` now; continuous WAL archiving (WAL-G) before real volumes** | WAL archiving at once | A dump is simple and restores anywhere. WAL-G narrows the loss from a day to about a minute, but needs a PostgreSQL image of our own; it is worth it once real money flows |
| **restic**: encryption on the server, deduplication, retention, integrity check | `pg_dump` files copied as they are | The storage only ever sees encrypted data; nightly dumps of a small database cost almost nothing once deduplicated |
| **Backblaze B2, on its free tier** | Contabo Object Storage; a paid service | Free up to 10 GB, which covers years of Kora's backups. Another provider than the server's: an incident at Contabo does not take the backups with the server |
| **The dump goes through a file** | `pg_dump \| restic` | A shell pipe would let restic store a truncated dump as a success when `pg_dump` fails half-way |
| **A weekly restore into a throwaway database**, failing unless every ledger transaction balances | trusting `restic check` | A backup is only proven by restoring it, and a restored ledger only by its own invariant |
| **The real restore keeps owners and privileges** | `--no-owner --no-acl` | They are what keeps `kora_app` from updating or deleting a ledger entry |
| **systemd timers on the host** | a cron container in the Compose stack | A missed run after a reboot is caught up (`Persistent`), logs go to journald, and nothing is added to the application's stack |

## Consequences

- The worst case loses up to a day of transactions, until WAL-G is in place.
- `RESTIC_PASSWORD` must live outside the server, in a password manager: without it the backups
  cannot be read.
- The free tier holds 10 GB; past it, storage is billed by the gigabyte.
- A deletion from the server is recoverable for 30 days through the bucket's version retention.
