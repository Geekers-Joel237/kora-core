# Continuous integration

What runs on a pull request and on a push, what blocks a merge, and how SonarQube Cloud is set
up. The decision behind it is [ADR-010](../adr/ADR-010-sonarqube-cloud.md); the plan it follows
is [technical-foundation.md](../technical-foundation.md).

## 1. The API pipeline — `.github/workflows/api-ci.yml`

Runs on every pull request into `develop` or `main`, and on every push to them.

| Step | Fails when |
|---|---|
| `step-security/harden-runner` | never yet: audit mode, it records the runner's outbound traffic |
| Scope | — a pull request that only touches `mobile/` skips every step below and reports green |
| Gradle wrapper validation (`setup-gradle`) | `gradle-wrapper.jar` does not match a published Gradle release |
| `./gradlew unitTest` | a unit test fails — the answer in about 30 s |
| `./gradlew build` | any test level, an architecture test, the API contract or a coverage floor fails |
| `./gradlew sonar` — on a push to `develop` and a pull request into it | the SonarQube Cloud quality gate fails (`sonar.qualitygate.wait=true`) |

Every run writes its test totals on the run page, and on failure the class, the test and the
first line of the message of each failed test: `.github/scripts/test-summary.py` reads the JUnit
XML, with Python from the runner and no third-party action.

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
2. Store the URL as the repository secret `DISCORD_WEBHOOK_URL`. Whoever holds it can post in
   the channel: never in a file, revoke it in Discord if it leaks.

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
| Token | the `SONAR_TOKEN` repository secret, never in a file |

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
5. Generate a token (*My Account > Security*) and store it as the repository secret
   `SONAR_TOKEN` (*Settings > Secrets and variables > Actions*).

`main` is not analysed: it only receives the merges of `release/*` and `hotfix/*`, each analysed
already as a pull request into `develop`.

**In the IDE**: SonarQube for IDE, connected mode, bound to the project — the same rules as the
gate, before the push.

There is no local SonarQube server and no local analysis: an analysis sent from a workstation
would land on the project as the branch checked out there.
