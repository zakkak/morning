# Feature Specification: My open PRs status

**Feature Branch**: `001-my-prs`

**Created**: 2026-11-13

**Status**: Implemented (US1, US3 merged 2026-11-16; US2 merged 2026-11-26)

**Input**: User description: "Check my open GitHub PRs (in all repos) for required actions.
Check if CI runs have completed and if any failures are related to my changes. Sort: 1. PRs
with a review requesting changes, 2. PRs with CI failures I should take care of first,
3. the rest." (from the original `morning` skill)

> First feature. Its plan also sets up the project skeleton: Maven, Quarkus and Picocli;
> credentials; YAML configuration with typed sections (ADR-0008); the read-only GraphQL
> client; the table renderer; and the ArchUnit and GraphQL schema tests. hub4j, the cache
> and the LLM boundary arrive with feature 002 (research R1). See `docs/architecture.md`.

## Clarifications

### Session 2026-11-25

- Q: Should a PR with several unclassified failing checks get one LLM call per check, or one per PR? → A: One call per failure signature within a PR (002's `FailureSignature`): checks in the same PR with the same signature share one call and its verdict. The default `llm.max-calls` may be raised if live counts show 15 is too low.
- Q: Should a HIGH-confidence "not related" verdict move a PR out of the CI-failure group? → A: Yes, only for "not related" with HIGH confidence; "unsure" and lower confidence keep the PR in the CI-failure group.
- Q: Where should each verdict's reason appear in `morning prs` output? → A: Verdict and confidence in the "Failing checks" cell with a numbered reference; the reasons in a `Verdicts (LLM):` list below the table, one entry per signature (PR, check count, verdict, confidence, reason).

## User Scenarios & Testing *(mandatory)*

### User Story 1 - See which of my PRs need action, in priority order (Priority: P1)

Each morning I run `morning prs` and get one table of my open PRs across all
repositories, optionally limited by the `my-prs` section's org filters. It shows review state, CI state and merge conflicts, sorted so the PRs
that need me come first.

**Why this priority**: This is the first daily-usable command, and it needs no LLM.

**Independent Test**: Run against recorded fixtures covering a PR with changes requested,
a PR with failing CI, a green PR and a draft. Check the rows and their order.

**Acceptance Scenarios**:

1. **Given** a PR whose review decision is "changes requested", **When** I run
   `morning prs`, **Then** it appears in the first group, with action "address review".
2. **Given** a PR with a failing check that also failed on the most recent base-branch
   commit that ran a check with the same name (within the last 30 commits), **When** I run
   `morning prs`, **Then** the failure is marked "unrelated (fails on base)" and does not
   put the PR in the CI-failure group.
3. **Given** a PR with a failing check that passed on that most recent base-branch commit,
   or that has no base-branch counterpart, **When** I run
   `morning prs`, **Then** the PR is in the second group, with the failing check named.
4. **Given** a failing check whose earlier attempt on the same commit passed, **When** I
   run `morning prs`, **Then** it is marked "likely flaky".
6. **Given** a failing check that also fails on another of my open PRs to the same
   repository and base branch, and passes on no more of them than it fails on, counting
   only results within 14 days of mine, **When** I run `morning prs`, **Then** it is marked "likely unrelated (fails on other PRs)",
   naming those PRs, and does not put the PR in the CI-failure group.
7. **Given** a failing check on my only open PR to that repository and base branch, where
   it also fails on at least 2 of the 30 most recently updated open PRs by others to the
   same base, and on strictly more of them than it passes on, counting only results
   within 14 days of mine, **When** I run `morning prs`,
   **Then** it is marked the same way, with the counts.
8. **Given** a cancelled check, **When** I run `morning prs`, **Then** it is shown as
   cancelled, is not a failing check, and does not ask me to fix CI.
5. **Given** any table output, **When** the terminal is narrow, **Then** cells wrap and
   rows grow taller, and nothing is truncated.

---

### User Story 2 - Know whether a CI failure is caused by my change (Priority: P3)

For failures the rules cannot classify, an LLM judges whether the failure relates to my
change. It is given the changed file list and the failure excerpt, and it may pull one
file's diff. No rule can decide whether an arbitrary failure is caused by a given diff; the
rules (fails on base, fails on other PRs, flaky) are exhausted first.

**Why this priority**: It adds judgement on top of US1, which already works without it.

**Independent Test**: With mocked AI services, an unclassified failure gets a verdict of
"related", "not related" or "unsure", with its confidence and a reason. `--no-llm` shows "not analysed".

**Acceptance Scenarios**:

1. **Given** an unclassified failing check, **When** I run `morning prs`, **Then** exactly
   one LLM call is made for its failure signature, shared by every check in the same PR
   with that signature. The "Failing checks" cell shows the verdict, its confidence and a
   numbered reference, for example `not related (high) [2]: …`; the reason appears under
   that number in a `Verdicts (LLM):` list below the table.
2. **Given** the same PR, head SHA and failure signature on a later run, **When** I run `morning prs`,
   **Then** the cached verdict is used and no LLM call is made.
3. **Given** a PR whose failing checks are each either classified unrelated by a rule or
   given a "not related" verdict with HIGH confidence, **When** I run `morning prs`,
   **Then** the PR is sorted with the rest, not in the CI-failure group; with MEDIUM or LOW
   confidence, or "unsure", it stays in the CI-failure group.

### User Story 3 - Configure the routine (Priority: P1)

I describe my routine in `~/.config/morning/config.yaml`, or pass `--config`. Invalid
config is reported before any API call, naming the section and field.

**Why this priority**: Every section type depends on it. This feature introduces it.

**Independent Test**: Load `examples/zakkak.yaml` plus a set of invalid configs: unknown
section type, missing `repo`, a secret-looking value.

**Acceptance Scenarios**:

1. **Given** no config file and no `--config`, **When** I run any command, **Then** it
   exits non-zero with a message pointing to `examples/`.
2. **Given** a config with an unknown section type or a missing required field, **Then**
   the error names the section and the field, and no GitHub request is made.
3. **Given** `include-orgs` or `exclude-orgs` in the `my-prs` section, **Then** only PRs
   from matching orgs are listed.
4. **Given** `--section <name>`, **Then** only that section runs.

### Edge Cases

- `mergeable` is `UNKNOWN` (GitHub has not computed it yet): show "?", not "conflict".
- A PR has more than 100 checks: all are considered (paging).
- A check is from a non-Actions CI system: only its summary text is available to the LLM.
- A failing check's log has expired or has no text: it shows "not analysed (no log)" and no
  LLM call is made for it.
- The run's LLM budget is spent: the remaining checks show "not analysed (budget)", and a
  note says how many were skipped.
- The LLM's answer for one signature is unreadable: those checks show "not analysed
  (unreadable answer)"; the other signatures are still analysed.
- The LLM provider fails (rejected key, unreachable): the error is reported once, no further
  calls are made, the table is still printed, and the exit code is 1.
- No LLM key is set and neither `--no-llm` nor `llm.enabled: false` is given: exit 2 before
  any API call, naming the variable and `--no-llm`.
- No open PRs: print "No open PRs" and exit 0.
- GitHub token missing or invalid: clear error message, non-zero exit code, token never
  printed.

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: The system MUST list all open, non-archived PRs authored by the
  authenticated user across all repositories, filtered by the section's optional
  `include-orgs` and `exclude-orgs`.
- **FR-002**: For each PR, the system MUST show the review decision, CI state, the names
  of failing checks, merge-conflict state and draft state.
- **FR-003**: The system MUST classify each failing check as "unrelated (fails on base)",
  "likely unrelated (fails on other PRs)", "likely flaky", or unclassified, in that order
  of precedence, using deterministic rules only. Cancelled checks are not failing checks.
- **FR-004**: The system MUST sort PRs as: changes requested; then failing checks that are
  not classified as unrelated; then the rest. A failing check counts as unrelated when a
  rule classifies it so, or when the LLM verdict is "not related" with HIGH confidence.
  With `--no-llm`, only the rules apply. Within each group, the oldest update comes
  first.
- **FR-005**: The system MUST support `--format tty|md|json`, `--width` and `--no-llm`.
- **FR-006**: With an LLM enabled, the system MUST request a relatedness verdict only for
  unclassified failing checks, with one call per distinct failure signature within a PR,
  and cache it by (PR, head SHA, failure signature) (research R16). The calls count against
  the run's LLM budget (`llm.max-calls`, default 30; research R12).
- **FR-007**: The system MUST NOT write to GitHub (constitution Principle III).
- **FR-008**: The system MUST load configuration from `--config`, or from
  `~/.config/morning/config.yaml`, into typed sections, and validate it before any API
  call (ADR-0008). Configuration MUST NOT be a source of secrets.
- **FR-009**: Each verdict MUST be shown as "related", "not related" or "unsure" with a
  confidence of low, medium or high (constitution Principle II). In `tty` and `md` output the
  reason MUST appear in a list below the table headed `Verdicts (LLM):`, one entry per
  signature, referenced by number from the "Failing checks" cell. `--format json` MUST
  include the verdict, confidence and reason for each check, added to the existing schema.

### Key Entities

- **PullRequestStatus**: repository, number, title, URL, draft, review decision,
  mergeable, CI state, failing checks, action needed.
- **MorningConfig**: the list of sections (type, name, type-specific fields) and the
  `llm` settings.
- **CheckFailure**: check name, CI system, classification, verdict (optional), excerpt
  reference, failure signature (when an excerpt exists).

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: With 50 open PRs or fewer, `morning prs --no-llm` uses at most 3 GitHub API
  requests in a typical run, plus 1 per PR with more than 100 checks and 1 per distinct base
  branch of a PR with a failing check. *(Amended 2026-11-30: base histories are one request per
  branch, because one request for all of them went past GitHub's time limit; research R4.)*
- **SC-002**: The output order matches FR-004 for every fixture scenario.
- **SC-003**: No GitHub token or LLM key value appears in output, logs, or any prompt
  (verified by test).

## Assumptions

- Typically a few dozen open PRs at most.
- The token has read access to all repositories where I have open PRs.
- "Oldest update first" within a group surfaces stale work. Revisit after use.
