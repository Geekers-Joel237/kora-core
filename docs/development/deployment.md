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
| `postgres` | nothing | reached on the `kora` network as `postgres` |
| `app` | nothing | `KORA_IMAGE`; only the variables it reads, never the whole `.env`; read-only root, `/tmp` in memory, no capability, 1.5 GB |
| `caddy` | 80, 443/tcp, 443/udp | TLS from Let's Encrypt for `KORA_DOMAIN`; HSTS; `/actuator/**` and `/test/**` answer 404 |

Start order is enforced: `app` waits for a healthy `postgres`, `caddy` for a healthy `app`.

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

## 6. Not done yet

- Scanning and signing the image (Trivy, cosign), and its SBOM.
- Building and publishing it from CI, and deploying it: the CD half of the pipeline.
- **PostgreSQL backups.** The volume is the only copy of the ledger.
