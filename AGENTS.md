# Repository Instructions

Only modify a `README.md` file when the user explicitly requests that change.

## Branch names

Enable the versioned pre-push hook in each clone with `git config core.hooksPath .githooks`.

Create the GitHub issue before creating its branch. Name the branch `{prefix}/{issue}/{title}`, for example `feature/141/show-next-feed-card`. Every prefix requires a numeric issue number, including Task prefixes. The `task/` and `design/` prefixes are retired.

| Issue type | Prefix | Use it when |
| --- | --- | --- |
| Feature | `feature/` | Something users see or do is added or improved |
| Bug | `fix/` | Something didn't behave as intended |
| Task | `refactor/` | Code structure changes and behavior doesn't |
| Task | `docs/` | Only documentation changes |
| Task | `ci/` | Workflows or deployment change |
| Task | `chore/` | Anything else, including dependencies, tooling, and configuration |

The hook checks the push destination. It exempts `main`, `evidence/*`, tags, and branch deletions. Run its tests with `sh .githooks/tests/test-pre-push.sh`.

## Agent skills

### Issue tracker

Issues are tracked in GitHub Issues for `seheon99/joobjoob` via the `gh` CLI. See `docs/agents/issue-tracker.md`.

### Triage status

Default five-role vocabulary (`needs-triage`, `needs-info`, `ready-for-agent`, `ready-for-human`, `wontfix`), kept as the **Status** of each issue on GitHub Project 6 (shared with `seheon99/simjang-diary`). Never put these roles on an issue as labels: set the issue's Status on the project instead. See `docs/agents/triage-labels.md`.

### Domain docs

Single-context: one `GLOSSARY.md` and `docs/adr/` at the repo root. See `docs/agents/domain.md`.
