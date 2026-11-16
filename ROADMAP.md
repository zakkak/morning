# Roadmap

Ordered by priority. Each item links to its spec once one exists. Statuses: `idea` →
`specified` → `planned` → `in progress` → `done`.

| # | Feature | Spec | Status | Notes |
|---|---|---|---|---|
| 1 | My open PRs status (plus the project skeleton and YAML configuration) | [001-my-prs](specs/001-my-prs/spec.md) | done (US1, US3) | Merged 2026-11-16. **US2 (LLM relatedness) is still open**: implement it once 002 US3 has built the LLM boundary, as a follow-up on spec 001. |
| 2 | CI status for configured repositories | [002-ci-status](specs/002-ci-status/spec.md) | specified | **Next.** US3 introduces the LLM boundary (gateway, toolbox, redaction, cache). Also first use of hub4j: add the "no hub4j mutator" ArchUnit rule then (`docs/architecture.md`, Test strategy). Reuse `config.SecretPatterns` for redaction. Clarified 2026-11-16 (known-issue status rules, cancelled is not a failure, novelty by job name plus signature, LLM budget order); awaiting spec approval. |
| 3 | Review candidates for configured interests | [003-review-candidates](specs/003-review-candidates/spec.md) | specified | |
| 4 | Daily summary and `morning all` | [004-daily-summary](specs/004-daily-summary/spec.md) | specified | Includes the token and LLM-call report. |
| 5 | Native executable built with Mandrel | — | idea | Fast startup; dogfooding. Needs `quarkus-github-api` native support. |
| 6 | Distribution | — | idea | Open: a `morning` wrapper around `quarkus-run.jar` first, then a native binary? Install location? |
| 7 | More agent integrations | — | idea | Skills are already agent-agnostic in `.agents/skills` (ADR-0007). Add `specify integration install <agent>` only for agents that don't read `.agents/skills` (for example bob or copilot). |
| 8 | More tracking-issue strategies | — | idea | For example "open issues with label X opened by bot Y". Add when a real configured repository needs one (ADR-0008). |
| 9 | Other forges and trackers (GitLab, Jira) | — | idea | Out of scope for now (ADR-0008). Would need new fetchers. |
| 10 | Configurable peer-rule thresholds for `my-prs` | — | idea | Window (14 days), minimum failures (1 mine / 2 others), number of PRs (30). Fixed for now; make them section fields only if real use shows the defaults are wrong (001 research R11). |
| 11 | `my-prs` limits | — | idea | More than 50 PRs (search page size; a warning is shown); narrow terminals (below about 92 columns the 7-column table overflows rather than truncating); wide characters. See `docs/architecture.md`, "Known limitations". |

## Upgrades to track

- hub4j 2.0 at GA (ADR-0004).
- Quarkus 4.0 and quarkus-langchain4j 2.0 at GA (ADR-0002).
