# ADR-013 — Continuous Deployment from a Release Tag

**Date**: 2026-12-05
**Status**: Accepted
**Authors**: Kora Core Engineering — Ivan Joël Tchatchoua Bayon
**Related**: ADR-011 — Git Flow enforced · ADR-012 — The production image ·
`docs/development/deployment.md` §6, §7

---

## Context

The image and the server stack exist (ADR-012); nothing builds, publishes or deploys them. Kora
runs on one VPS. The repository is public, and Git Flow tags each release `api/vX.Y.Z` on
`main`, a tag the `release-tags` ruleset forbids moving or deleting.

## Decisions

| Decision | Rejected alternative | Why |
|---|---|---|
| **A release is a tag `api/vX.Y.Z` on `main`**; the workflow refuses a tag off `main` | every push to `main`; a manual run only | A deployment names a version; the tag cannot be moved under it |
| **An approval in the `production` environment** before each deployment, for tags `api/v*` only | deploying straight after the build | A wallet moves money; a human looks before it ships |
| **Every pull request builds and scans the image** | scanning at release time only | A broken `Dockerfile` or a vulnerable base blocks the pull request, not the release |
| **Trivy fails on a fixable HIGH or CRITICAL vulnerability** | failing on every finding | An unfixable finding has no action; a fixable one does |
| **Deploy by digest**, the tag only naming the release | deploying `api-vX.Y.Z` or `latest` | A digest cannot be republished under the same name |
| **Provenance attested through Sigstore, SBOM attached** | an unsigned image | Anyone can verify which workflow, on which commit, built the image |
| **A public package on GHCR** | a private one | The code is public; the server pulls without a credential to store and renew |
| **SSH with a forced command**: the key runs `kora-deploy` only, which validates its one argument | a key with a shell; a self-hosted runner on the server | `docker` group membership is root-equivalent: the key must not be a shell. A runner on the production server would run workflow code there |
| **The server checks out the release tag** for its Compose files and Caddyfile | copying files from the runner | The key can copy nothing; the files are exactly the release's |
| **Automatic rollback** to the previous release when the new one is not healthy within 180 s | a manual rollback only | A failed start costs minutes, not an incident |

## Consequences

- Releasing is a pull request into `main` and a tag; deploying is one approval.
- Rolling back across a migration does not work: Flyway refuses an application older than its
  schema. Migrations stay additive — expand, then contract a release later — and a release
  that migrates is fixed forward.
- `kora-deploy` lives outside the clone, owned by root, and is reinstalled by hand when it
  changes: a release cannot rewrite the script that deploys it.
- One instance: a deployment costs about one failed request. Zero downtime needs two instances.
