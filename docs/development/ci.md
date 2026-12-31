# Continuous integration

What runs on a pull request and on a push, what blocks a merge, and how SonarQube Cloud is set
up. The decision behind it is [ADR-010](../adr/ADR-010-sonarqube-cloud.md); the plan it follows
is [technical-foundation.md](../technical-foundation.md).

## 1. The API pipeline — `.github/workflows/api-ci.yml`

Runs on every pull request into `develop` or `main`, and on every push to them.

| Step | Fails when |
|---|---|
| `step-security/harden-runner` | a step calls a host outside the job's `allowed-endpoints` (`egress-policy: block`): a compromised action or dependency cannot send anything elsewhere. A new tool that needs a new host adds it there, in a `guardrail-change` pull request |
| Scope | — a pull request that only touches `mobile/` skips every step below and reports green |
| Gradle wrapper validation (`setup-gradle`) | `gradle-wrapper.jar` does not match a published Gradle release |
| `./gradlew unitTest` | a unit test fails — the answer in about 30 s |
| `./gradlew build` | any test level, an architecture test, the API contract or a coverage floor fails |
| `./gradlew sonar` — on a push to `develop` and a pull request into it | the SonarQube Cloud quality gate fails (`sonar.qualitygate.wait=true`) |
| **Container image**, a job of its own, in parallel | the production image does not build, or Trivy finds a fixable HIGH or CRITICAL vulnerability in it — the scan a release runs too ([deployment.md](./deployment.md) §6) |
| **Monitoring configuration**, a job of its own, in parallel | an alert rule does not parse or its `promtool` tests fail; the Discord contact point or the notification policy is malformed, or the policy names another receiver; the agent's configuration does not validate; a script of `deploy/` has a syntax error (ADR-016) |

A failed test is printed in the log of the step that ran it, with its class, its name and its
message: `testLogging` in `build.gradle`, the same output as on a workstation.

Dependencies come from Google's mirror of Maven Central,
`maven-central.storage-download.googleapis.com`, declared before `mavenCentral()` in
`build.gradle`. Maven Central limits downloads per IP address, and GitHub-hosted runners share
theirs: a run with a cold cache was refused with `429 Too Many Requests`. The mirror serves the
same artifacts; Maven Central stays as the fallback for anything the mirror does not hold yet.
That the files are the right ones is for dependency verification to prove, whatever the source
(`technical-foundation.md` §9).

On failure, the test reports and any `*.received.json` are kept for 7 days as the
`test-reports` artifact.

Whatever the outcome, a second job, **Discord notification**, posts it to the team channel: passed
or failed — a run cancelled by a newer push to the same pull request is not posted — the pull request or the push, the branch, the commit, the author and a link to
the run. It is plain `curl` and `jq`, no third-party action. The pull request title and the branch
name are untrusted: they reach the script through `env:` and are JSON-encoded by `jq`, never
interpolated, and `allowed_mentions` is empty, so a title reading `@everyone` pings nobody. A
Discord outage gives a warning, never a red pipeline; without the secret, nothing is sent.

**Setting up Discord**, once:

1. In the Discord server, *Server Settings > Integrations > Webhooks > New Webhook*; name it
   *Kora CI*, choose the channel, *Copy Webhook URL*.
2. Store the URL as the secret `DISCORD_WEBHOOK_URL` of the environment `discord`
   (*Settings > Environments*). Whoever holds it can post in
   the channel: never in a file, revoke it in Discord if it leaks.

Each secret belongs to a GitHub environment, `sonarqube-cloud` or `discord`, and reaches only the
job that declares it: a repository secret would be readable by any job of any workflow.

Pinned and least-privileged: every action by commit SHA with its version in a comment, the
workflow token with no permission at the top and `contents: read` for the job, the checkout
without persisted credentials. `actionlint` and `zizmor --persona=auditor` report nothing on it:

```bash
docker run --rm -v "$PWD:/repo" -w /repo rhysd/actionlint:1.7.7
docker run --rm -v "$PWD:/repo" -w /repo ghcr.io/zizmorcore/zizmor:1.16.3 --persona=auditor --offline .github/workflows/
```

## 2. SonarQube Cloud

| Setting | Value |
|---|---|
| Organization | `geekers-joel237` |
| Project | `Geekers-Joel237_kora-core`, *kora-core* |
| Analysis | CI only — Automatic Analysis **off** |
| Coverage | JaCoCo's XML; the exclusions are `coverageExclusions` of `gradle/coverage.gradle`, shared with JaCoCo |
| Token | the secret `SONAR_TOKEN` of the environment `sonarqube-cloud`, never in a file |

`gradle/sonar.gradle` holds the scanner's side. The server's side is set in SonarQube Cloud, and
recorded here so it can be rebuilt:

| Server setting | OSS plan | Free plan |
|---|---|---|
| Main branch | **renamed `develop`** | **renamed `develop`**: the Free plan analyses only the main branch and the pull requests into it |
| Quality gate | custom, `technical-foundation.md` §10: coverage ≥ 90 %, 0 bugs, 0 vulnerabilities, 0 unreviewed hotspots, duplication < 3 %, maintainability A | *Sonar way*, built in and read-only |
| New code | previous version | previous version |

New code is measured from the previous version, `version` in `build.gradle`: a release branch
raises it, so new code restarts at each release.

**Setting it up**, once, by a maintainer:

1. Sign in to SonarQube Cloud with GitHub; import the organization `Geekers-Joel237`, key
   `geekers-joel237`; apply for the OSS plan.
2. Import the repository: SonarQube Cloud creates the project `Geekers-Joel237_kora-core`, bound to
   it, with its main branch named `main`.
3. *Administration > Analysis Method*: turn Automatic Analysis **off**. The import turns it on
   and analyses the default branch, `main`, at once — without coverage or version, and in
   conflict with the analysis from CI.
4. *Administration > Branches and Pull Requests*: rename the main branch `develop`. Set the
   quality gate from the table above.
5. Generate a token (*My Account > Security*) and store it as the secret `SONAR_TOKEN` of the
   environment `sonarqube-cloud` (*Settings > Environments*).

`main` is not analysed: it only receives the merges of `release/*` and `hotfix/*`, each analysed
already as a pull request into `develop`.

**In the IDE**: SonarQube for IDE, connected mode, bound to the project — the same rules as the
gate, before the push.

There is no local SonarQube server and no local analysis: an analysis sent from a workstation
would land on the project as the branch checked out there.

## 3. Git Flow and branch protection

### The Git Flow workflow — `.github/workflows/git-flow.yml`

Runs on every pull request into `develop` or `main`, and again when its labels or its base
change. Four jobs, each a required check:

| Check | Fails when |
|---|---|
| **Branch and base** | the branch name does not match its base: into `develop`, `feature/`, `fix/`, `hotfix/` or a release; into `main`, `hotfix/` or `release/(api\|mobile)-v<major>.<minor>` only |
| **Commit messages** | a commit of the pull request — `git log --no-merges <base>..<head>`, never the whole history — is not a Conventional Commit of `CONTRIBUTING.md` §6. Into `main`, commits already on `develop` are left out: a release is judged on its own commits, not on the history it carries |
| **Guardrail label** | the pull request changes `.github/` without the label `guardrail-change`: it cannot quietly weaken the rules it is judged by |
| **Workflow lint** | `.github/` changed and `actionlint` or `zizmor --persona=auditor` reports anything; both run as images pinned by digest |

The logic lives in `.github/scripts/check-branch.sh` and `check-commits.sh`, POSIX shell with
no dependency, runnable locally:

```bash
sh .github/scripts/check-branch.sh feature/my-change develop
sh .github/scripts/check-commits.sh origin/develop HEAD
```

The workflow triggers on `pull_request`, never `pull_request_target`, which would run a fork's
code with a write token. The branch name and the commit subjects are untrusted: they reach the
scripts through `env:` and quoted arguments, never interpolated. A branch named
`feature/a";curl${IFS}x|sh;#` is refused and nothing runs.

### The rulesets — `.github/rulesets/`

The applied rulesets are committed, and changed in the same pull request as any setting:

| Ruleset | Targets | Rules |
|---|---|---|
| `develop.json`, `main.json` | the branch | no deletion, no force-push; a pull request with **0 approvals** — GitHub refuses self-approval, so a second account would only fake it — every conversation resolved, **merge commits only**; the seven required checks, from GitHub Actions only, on a branch **up to date** with its base |
| `release-tags.json` | `api/v*`, `mobile/v*` | a release tag can be neither deleted nor moved |

The seven required checks are *API build and quality gate*, *Container image*, *Monitoring configuration* and the four Git
Flow checks. The
Discord notification is not one. The **bypass list is empty**: the administrator is held to the
rules too. Breaking glass is a pull request that changes the ruleset, labelled
`guardrail-change`. Signed commits are not required yet: they will be, once every maintainer
signs.

The merge queue would batch concurrent pull requests, but GitHub offers it to organisation-owned
repositories only; *up to date before merging* is what guarantees that the checks ran on the
exact result of the merge.

**Applying them**, once, by an administrator, after this pull request is merged — a required
check must have reported at least once, or every pull request waits for it forever:

1. *Settings > Rules > Rulesets > New ruleset > Import a ruleset*, for each of the three files.
2. *Settings > General > Pull Requests*: allow merge commits only; turn on *Automatically delete
   head branches*.
3. *Settings > Actions > General*: workflow permissions **read-only**; require approval for
   workflows from outside collaborators.
4. *Issues > Labels*: create `guardrail-change`.
5. *Settings > Code security*: secret scanning with push protection, private vulnerability
   reporting.
