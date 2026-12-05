# ADR-011 — Git Flow Enforced by CI and Rulesets

**Date**: 2026-12-05
**Status**: Accepted
**Authors**: Kora Core Engineering — Ivan Joël Tchatchoua Bayon
**Related**: ADR-010 — SonarQube Cloud · `CONTRIBUTING.md` §3, §6 ·
`docs/development/ci.md` §3 · `docs/technical-foundation.md` §1, §5

---

## Context

`CONTRIBUTING.md` described Git Flow and Conventional Commits, and nothing enforced either. On
2026-12-05 no branch of the repository was protected, `main` had 82 commits of delay on
`develop` and no release had ever been tagged. The history still carries the retired
`[#payment] feature:` subjects. The repository is public, has one maintainer, belongs to a user
rather than an organisation, and holds two products: the API and the mobile app.

## Decisions

| Decision | Rejected alternative | Why |
|---|---|---|
| **Commit lint in POSIX shell, over the pull request's range** `<base>..<head>` | commitlint; a date-based exemption | No Node dependency to scan or update, runnable locally. A range judges every new commit, a back-dated one included, and never the retired history |
| **The label `guardrail-change`** is required on any pull request that changes `.github/` | CODEOWNERS review | With one maintainer, GitHub refuses self-approval: every such pull request would deadlock |
| **Rulesets with an empty bypass list, 0 approvals**, enforced on the administrator | an administrator bypass; a second account to approve | A bypass makes every rule optional for the one person who merges. A second account only fakes an independent review |
| **Merge commits only**, *up to date before merging* | squash or rebase; the merge queue | Git Flow keeps each branch's history on `develop` and `main`. The merge queue exists for organisation-owned repositories only |
| **Two release lines**, `release/api-v*` and `release/mobile-v*`, tagged `api/vX.Y.Z` and `mobile/vX.Y.Z` | one `vX.Y.Z` for the repository | The API and the app ship on their own schedule: a mobile fix is not an API release |
| **Signed commits: not yet** | required now | No commit of the maintainer is signed today; the rule would refuse every merge. It joins the ruleset in its own pull request once signing is set up |

The rulesets are committed under `.github/rulesets/` and changed in the same pull request as the
setting they describe, so drift shows in the history.

## Consequences

- A direct push, a force-push or a deletion on `develop` and `main` is refused, for the
  administrator too. Breaking glass is a pull request that changes the ruleset.
- A required check has to report on every pull request, or the pull request waits forever: the
  API pipeline filters its paths inside the job, never in its trigger.
- The rulesets can only be applied once the checks they require have run at least once.
- Until commits are signed, nothing proves who wrote a commit beyond the push credentials.
