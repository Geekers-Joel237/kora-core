# ADR-015 — Point-in-Time Recovery with WAL-G

**Date**: 2026-12-06
**Status**: Accepted
**Authors**: Kora Core Engineering — Ivan Joël Tchatchoua Bayon
**Related**: ADR-012 — The server stack · ADR-014 — Nightly backups ·
`docs/development/deployment.md` §8, §9 · `docs/development/server-setup.md` phase 10

---

## Context

ADR-014 left the worst case at a day of lost transactions: the nightly dump is the only copy. For
a wallet, a day of payments that no longer exist is a day of balances nobody can explain.
PostgreSQL can archive every WAL segment as it is written; replayed over a base backup, they
bring the database back to any instant. ADR-014 deferred this because WAL-G, the archiver, would
need a PostgreSQL image of our own.

## Decisions

| Decision | Rejected alternative | Why |
|---|---|---|
| **WAL-G**, continuous archiving through `archive_command`, a base backup every night | pgBackRest; `pg_receivewal` in a sidecar | One static-enough binary, S3-compatible storage, libsodium encryption, retention and restore in the same tool. pgBackRest wants a repository host or a configuration file of its own; a sidecar adds a service to keep alive |
| **PostgreSQL on Debian, `postgres:17.7-trixie`** | staying on Alpine; building our own image | WAL-G is released for glibc only; under Alpine's musl it does not start. Debian's official image runs WAL-G's own release binary unchanged, and the same 17.7 server; an image of our own would be one more thing to build, scan and publish |
| **The binary installed on the host, its SHA-256 checked, mounted read-only — WAL-G v3.0.9** | baked into an image; v3.0.10 | No image to maintain. The version and checksum live in `server-setup.md`, phase 10; upgrading is replacing one file. v3.0.10 reserves each base backup's name with a conditional write, `If-None-Match`, that Backblaze B2 answers `501 NotImplemented`, with no setting to skip it: found at the first base backup |
| **`archive_timeout=60`** | the default, a segment archived only when full | On a quiet database a 16 MB segment can take hours to fill. Sixty seconds bounds the loss to about a minute; a nearly empty segment compresses to a few kilobytes |
| **The same B2 bucket as restic, prefix `kora-wal`, its own encryption key** | a second bucket | One key to restrict, one lifecycle rule. The WAL-G key, like restic's password, lives in the password manager |
| **Seven nightly base backups kept** | more | Seven days of point-in-time recovery; restic's dumps keep the longer history, a year of monthly copies |
| **The weekly check restores both**: the latest dump, and the latest base backup with every archived segment replayed, each into a throwaway database, each failing unless the ledger balances | checking the dump only | An archive is only proven by replaying it. The throwaway copy runs with `archive_mode=off`: once promoted, it must never push its own timeline into the archive |
| **`pg_dump` and restic stay** | WAL-G alone | A dump restores into any PostgreSQL version and survives a broken archive chain; the two fail in different ways |

## Consequences

- The worst case loses about a minute of transactions, and the database can be brought back to
  any instant of the last seven days (`deployment.md` §9.2).
- `walg.env` is read by the PostgreSQL container: it holds the bucket's key and the encryption
  key. Losing the encryption key makes the archive unreadable.
- Moving an existing volume from Alpine to Debian changes how text is compared: musl orders by
  code point, glibc by locale. Until every index on a text column is rebuilt, a lookup can miss a
  row that exists — observed on a copy: an indexed `WHERE n = 'a'` found nothing before
  `reindexdb`, the row after. The switch is made with the application stopped, and the database
  serves again only once reindexed (`server-setup.md` §10.3). A development volume created under
  Alpine is reindexed the same way, or recreated.
- The Debian image ships no certificate authorities: WAL-G borrows the host's bundle, mounted
  read-only, kept current by Ubuntu's updates. Without it, no TLS connection to B2 — found at the
  first deployment, fixed by `api/v0.4.1`.
- If archiving fails, PostgreSQL keeps the segments on its disk and retries; a long outage of the
  storage fills the volume. `pg_stat_archiver` shows the failures.
- Storage grows with the write volume: about 16 MB per full segment before compression, seven
  days of them. The free tier's 10 GB covers Kora's volumes for a long while.
