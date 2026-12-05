# ADR-010 — Code Quality in SonarQube Cloud, Analysed in CI

**Date**: 2026-12-05
**Status**: Accepted
**Authors**: Kora Core Engineering — Ivan Joël Tchatchoua Bayon
**Related**: ADR-006 — Compose topology · `docs/technical-foundation.md` §2, §10 ·
`docs/development/ci.md`

---

## Context

On 2026-12-01 (`d862d4c`) a SonarQube Community Build joined the Compose stack, in development
and in production, with its own PostgreSQL. It was analysed by hand with `./gradlew sonar`.

Three facts made that placement wrong once a pipeline was planned:

- **The analysis runs on GitHub-hosted runners.** They must reach the server: a self-hosted
  SonarQube would have to be published on the internet with TLS, or analysed from a runner
  installed on the production VPS.
- **The Community Build analyses one branch.** No branch analysis, no pull request analysis:
  the quality gate could never block a merge, only report after it.
- **The production VPS has 4 vCPU and 8 GB.** SonarQube's embedded Elasticsearch asks for 2 to
  4 GB of it, beside the service that moves money.

## Options

| Option | Gate blocks a PR | Runs where | Cost |
|---|---|---|---|
| Community Build on the VPS | no | the VPS, exposed or with a local runner | 2–4 GB of the 8, a public admin surface, upgrades and backups |
| Developer Edition on the VPS | yes | same | a licence, plus every cost above |
| **SonarQube Cloud** | yes, on the OSS plan; on the Free plan for PRs into the main branch | SonarSource | the code is read by a third party — it is public already |

## Decision

**SonarQube Cloud, analysed from CI.** `api-ci.yml` runs `./gradlew build`, then
`./gradlew sonar` with `sonar.qualitygate.wait=true`: the job fails when the gate fails, so the
pipeline's own check carries the gate, and a pull request that only touches `mobile/` still
reports.

The repository is MIT-licensed, so it is eligible for the **OSS plan**: custom quality gates,
every branch and every pull request. Until it is granted, the **Free plan** applies: the built-in
*Sonar way* gate, and analysis of the main branch and of the pull requests that target it. Under
Git Flow every pull request targets `develop`, so the project's main branch in
SonarQube Cloud is `develop`.

SonarQube leaves the Compose stack in every environment. Locally, SonarQube for IDE in
connected mode applies the same rules as the project.

## Consequences

- No server to run, upgrade or back up; 2 to 4 GB stay with Kora on the VPS.
- Automatic Analysis must stay off in the project: SonarSource does not support it beside a
  CI-based analysis.
- The gate and the quality profile live in SonarQube Cloud, not in the repository. They are
  written down in `docs/development/ci.md`; provisioning them through the Web API is left to
  do.
- Pull requests from forks run without the `SONAR_TOKEN` secret, and so without analysis.
- The *Sonar way* gate asks 80 % coverage on new code, below the 90 % of
  `technical-foundation.md` §10. The JaCoCo floors of `verifyCoverage` stay the stricter gate
  until the OSS plan allows a custom one.
