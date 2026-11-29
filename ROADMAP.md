# Roadmap

Ordered by priority. Each item links to its spec once one exists. Statuses: `idea` →
`specified` → `planned` → `in progress` → `done`.

| # | Feature | Spec | Status | Notes |
|---|---|---|---|---|
| 1 | My open PRs status (plus the project skeleton and YAML configuration) | [001-my-prs](specs/001-my-prs/spec.md) | done | US1 and US3 merged 2026-11-16, US2 (LLM relatedness) merged 2026-11-26. Live LLM run 2026-11-26 (6 calls, 26,007 / 915 tokens, then fully cached; R22). One `fast` call per failure signature within a PR (live: 14 unclassified checks → 10 signatures), HIGH-confidence "not related" verdicts count as unrelated, reasons in a `Verdicts (LLM):` list; default budget 30; `prs` now needs the LLM key unless `--no-llm`. |
| 2 | CI status for configured repositories | [002-ci-status](specs/002-ci-status/spec.md) | done | Merged 2026-11-24. Built the LLM boundary (gateway, tools, redaction, verdict cache), hub4j with the mutator allowlist, and the cache. ADR-0009 (tracking config), ADR-0010 (platform BOM). Live LLM analysis checked with a real key on 2026-11-24 (second run fully cached, SC-001). |
| 3 | Review candidates for configured interests | [003-review-candidates](specs/003-review-candidates/spec.md) | done | Merged 2026-11-25 (US1, US2). Live: 341 PRs in 8 requests (SC-001); `--explain` 5 calls (4,902 / 369 tokens), then fully cached. SC-002 (80% relevant) needs two weeks of use and tuning of the interests. Constitution 1.0.2: hints are labelled, not verdicts. |
| 4 | Daily summary and `morning all` | [004-daily-summary](specs/004-daily-summary/spec.md) | done | Merged 2026-11-25 (US1, US2). Live: 1 summary call (2,176 tokens), then fully cached; SC-002 baseline 1.74M tokens (the original skill's run of 2026-11-25). |
| 5 | Native executable built with Mandrel | [005-native-executable](specs/005-native-executable/spec.md) | done | `./mvnw package -Dnative`; startup 0.03 s against 0.6 s on the JVM. `./mvnw verify -Dnative` runs every launch test against the executable, offline (ADR-0011). A live native `all --explain` run with the LLM worked (2026-11-27). Merged 2026-11-27. |
| 6 | Upgrade to Quarkus 4.0 | — | idea | Quarkus 4.0 is GA (platform 4.0.1 on 2026-11-27; we use 3.40.1.2). The platform's `quarkus-langchain4j-bom` 4.0.1 pins quarkus-langchain4j 2.0.0.CR1, not a GA (ADR-0010); ADR-0002 asks for both at GA. quarkus-github-api 2.0.0.CR7 (hub4j 2.0-rc.7) is the line built on Quarkus 3.33; 1.330.0 (hub4j 1.330) is the latest 1.x. Rerun `./mvnw verify -Dnative` (ADR-0011). |
| 7 | Colours and symbols in terminal output | [006-coloured-output](specs/006-coloured-output/spec.md) | done | Tones per value (good, warn, bad, muted, heading) in `tty` output only when colour is on (`--format tty`, a terminal, no `NO_COLOR`, `TERM` not `dumb`); `✓ ✗ ●` in status cells; `md`, `json` and saved results unchanged. Table widths in display columns, so emoji and CJK titles stay aligned. No new dependency. JVM and native output byte-identical in a terminal (live 2026-11-29); readability judged OK by the maintainer (SC-006). Merged 2026-11-29. |
| 8 | Distribution | — | idea | Open: a `morning` wrapper around `quarkus-run.jar` first, then a native binary? Install location? Investigate JReleaser, and publishing native binaries for Linux x64. The release process runs in GitHub (Actions workflow, GitHub Releases). |
| 9 | More agent integrations | — | idea | Skills are already agent-agnostic in `.agents/skills` (ADR-0007). Add `specify integration install <agent>` only for agents that don't read `.agents/skills` (for example bob or copilot). |
| 10 | More tracking-issue strategies | — | idea | For example "open issues with label X opened by bot Y". Add when a real configured repository needs one (ADR-0008). |
| 11 | Other forges and trackers (GitLab, Jira) | — | idea | Out of scope for now (ADR-0008). Would need new fetchers. |
| 12 | Configurable peer-rule thresholds for `my-prs` | — | idea | Window (14 days), minimum failures (1 mine / 2 others), number of PRs (30). Fixed for now; make them section fields only if real use shows the defaults are wrong (001 research R11). |
| 13 | `my-prs` limits | — | idea | More than 50 PRs (search page size; a warning is shown); narrow terminals (below about 92 columns the 7-column table overflows rather than truncating). Wide characters are handled since 006. See `docs/architecture.md`, "Known limitations". |
| 14 | Strip control characters from fetched text | — | idea | PR titles, job names and LLM reasons reach the terminal as they are, escape sequences included (006 research R9). Replace C0/C1 controls in `tty` and `md` output. |

## Upgrades to track

- hub4j 2.0 at GA (ADR-0004). Latest on 2026-11-27: 2.0-rc.7.
- quarkus-langchain4j 2.0 at GA (ADR-0002). Latest on 2026-11-27: 2.0.0.CR1. Quarkus 4.0 is GA: item 6.
