# ADR-012 — The Production Image and the Server Stack

**Date**: 2026-12-05
**Status**: Accepted
**Authors**: Kora Core Engineering — Ivan Joël Tchatchoua Bayon
**Related**: ADR-006 — Compose topology · ADR-011 — Git Flow enforced ·
`docs/development/deployment.md` · `docs/technical-foundation.md`, *Later, with roadmap Step 9*

---

## Context

Kora is to run on one VPS, 4 vCPU and 8 GB, from a CI/CD pipeline. Until now the application ran
on the host (`./gradlew bootRun`) and the production Compose file held PostgreSQL alone. ADR-006
anticipated the move: `DB_HOST` becomes `postgres`, the application joins the `kora` network,
and the database port need not be published any more.

## Decisions

| Decision | Rejected alternative | Why |
|---|---|---|
| **A multi-stage `Dockerfile`**: Gradle builds the jar, `jarmode=tools` extracts its layers | Jib or buildpacks, as `technical-foundation.md` first planned | One readable file the CI and a workstation build the same way. The layers give the same benefit: Kora's code is a 475 KB layer, its dependencies a separate 71 MB one, so a release that changes no dependency ships 475 KB |
| **Distroless Java 21 on Debian 13, `nonroot`** | Debian 12 distroless; Temurin JRE on Alpine | No shell, no package manager, nothing to use after an intrusion. The Debian 12 variant still shipped Java 21.0.10, three security updates behind; the Debian 13 one ships Temurin 21.0.13.1, the build stage's own |
| **A compiled Java probe as the health check**, on `/actuator/health/readiness` | `curl` or `wget` in the image | Distroless has neither. The probe is one class, compiled in the build stage, run with a 16 MB heap |
| **Hardened container**: read-only root file system with `/tmp` in memory, every capability dropped, `no-new-privileges`, a 1.5 GB limit with the heap at 75 % of it | defaults | A compromised process can neither write a binary, nor gain a privilege, nor starve PostgreSQL |
| **Every image pinned by digest** | tags | A tag can be moved under the same name |
| **Caddy terminates TLS**, certificates from Let's Encrypt, HSTS | Nginx and certbot | One small configuration file and automatic renewal |
| **The edge refuses `/actuator/**` and `/test/**`**; the database publishes no port | exposing health for monitoring | Nothing internal is reachable from the internet; an operator reaches PostgreSQL through `docker compose exec` |
| **springdoc off in the `prod` profile** | serving `/v3/api-docs` | The contract is published in `api-contract/`. Served by the API, it would describe every route to anyone, the operator ones included |
| **No active health check in Caddy**, `lb_try_duration 10s` instead | an active check | With one instance, an active check refused all traffic for up to 15 s after each restart. Measured after the change: one failed request out of forty during a full restart |

## Consequences

- The application and Caddy are declared in `docker-compose.prod.yml` only: development keeps
  the application on the host, as ADR-006 has it.
- `KORA_IMAGE` and `KORA_DOMAIN` are required: Compose refuses to start without them.
- One instance means a restart costs about one failed request a second for a second or two;
  zero downtime needs two instances and a switch, left to the deployment pipeline.
- Caddy 2.11 adds a `Via: 1.1 Caddy` response header that its configuration does not remove:
  it names the proxy, not its version.
- Not done yet: the image is neither scanned nor signed, and PostgreSQL has no backup. Both
  come before the first real customer.
