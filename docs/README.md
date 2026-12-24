# KORA Core documentation

Where everything is, by what you want to do.

## Contribute

| Document | Read it to |
|---|---|
| [CONTRIBUTING.md](../CONTRIBUTING.md) | make a change and get it merged: workflow, commits, checklist |
| [development/local-setup.md](./development/local-setup.md) | run the stack: environment file, containers, profiles, IDE |
| [development/testing.md](./development/testing.md) | write a test, run the four levels, read the coverage gate and the API contract |
| [development/database.md](./development/database.md) | write a migration, constrain an enum column, understand the database roles |
| [development/ci.md](./development/ci.md) | know what a pull request must pass, and how SonarQube Cloud is set up |
| [development/deployment.md](./development/deployment.md) | build the image, run the production stack, deploy a release, back up and restore the database |
| [development/server-setup.md](./development/server-setup.md) | build the production server from scratch, step by step, to the first deployment |
| [development/monitoring.md](./development/monitoring.md) | read the state of production, act on an alert, add and test a rule, silence alerts during a load test |
| [development/incident-response.md](./development/incident-response.md) | act on a production incident: from a symptom to a procedure, money after an incident, rotating secrets, the post-mortem |
| [development/troubleshooting.md](./development/troubleshooting.md) | fix what usually goes wrong |

## Understand the design

| Document | Read it to |
|---|---|
| [architecture/sequence-diagrams.md](./architecture/sequence-diagrams.md) | follow a request through the layers: the command road, cash-out, cash-in, transfer, reads, authentication, the expiry job |
| [architecture/deployment-diagram.md](./architecture/deployment-diagram.md) | see where Kora runs in production: the VPS and its containers, the road from a tag to the server, the backups and their weekly check |
| [engineering-standards.md](./engineering-standards.md) | the principles, the definition of done, the testing strategy, the architecture and the conventions |
| [../CLAUDE.md](../CLAUDE.md) | the invariants, the domain vocabulary and the rules a review applies to a diff |
| [adr/](./adr/README.md) | every significant decision, and what it cost |
| [../api-contract/payments.openapi.json](../api-contract/payments.openapi.json) | the published contract of the payment API |
| [problems.md](./problems.md) | every error code the API returns, what raises it and what a client should do |
| [design/steps/](./design/steps) | the design notes of each roadmap step |

## Follow the project

| Document | Read it to |
|---|---|
| [../ROADMAP.md](../ROADMAP.md) | the single roadmap: steps, exit gates, dependencies |
| [../CHANGELOG.md](../CHANGELOG.md) | what each release of the API brought, from `api/v0.3.0` on |
| [kora-core-state-of-view-v3.md](./kora-core-state-of-view-v3.md) | what holds today and what does not: the invariants, the decisions and their price, the limits still open, what comes next |
| [kora-core-state-of-view-v2.md](./kora-core-state-of-view-v2.md) · [kora-core-state-of-view.md](./kora-core-state-of-view.md) | earlier reviews, kept as written |
| [technical-foundation.md](./technical-foundation.md) | the quality machinery: CI, coverage, static analysis, supply chain — done and to do |

## Operate

| Document | Read it to |
|---|---|
| [../perf/PERF.md](../perf/PERF.md) | run a load-test campaign with k6 and Grafana |
| [../perf/SIMULATION.md](../perf/SIMULATION.md) | understand the simulated traffic |
| [../SECURITY.md](../SECURITY.md) | report a vulnerability |

## Mobile client

| Document | Read it to |
|---|---|
| [../mobile/README.md](../mobile/README.md) | run Kora Mobile, the React Native client |
| [../mobile/docs/](../mobile/docs/README.md) | its specification: requirements, API contract, design system, architecture |
