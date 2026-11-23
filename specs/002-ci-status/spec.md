# Feature Specification: CI status for configured repositories

**Feature Branch**: `002-ci-status`

**Created**: 2026-11-13

**Status**: Draft

**Input**: User description, from the original `morning` skill: "Check the CI job results
in graalvm/mandrel and perform a root cause analysis. Let me know if the observed issues
are new or seen in the previous run as well. Look up the issues the CI automation creates
and see if they link to some known issue. One row per run/job, with columns for
previously-unknown issue, tracked issues (named and linked), and whether known issues
are fixed, have open PRs, or need someone."

This is generalised to a `ci-status` section type that works for any configured
repository (ADR-0008). Its scope rules are in ADR-0005. The reference configuration is the
graalvm/mandrel section in `examples/zakkak.yaml`.

## Clarifications

### Session 2026-11-16

- Q: Should known-issue status come only from issue state, assignees and linked PRs, or also from labels? → A: State, `stateReason`, assignees and linked PRs only; no labels, nothing configurable.
- Q: Does a `cancelled` job count as failed? → A: No. Cancelled is its own outcome (as in 001, research R11 B): no row, signature or LLM call; groups whose latest run has only cancelled and successful jobs appear in the footer as "cancelled"; a run cancelled as a whole is skipped in favour of the latest non-cancelled completed run.
- Q: Does "seen before" compare job names or failure signatures? → A: Job names (after normalising matrix names) decide; if the job also failed in the previous run but with a different signature, the row says "seen before, different failure".
- Q: Which unmatched signatures are analysed when they exceed the LLM call budget (`llm.max-calls`)? → A: "new" first, then "seen before, different failure", then the rest; ties by section then row order. Over-budget rows show "not analysed (budget)", with a one-line note of how many were skipped.
- Q: What if the LLM key is missing? → A: An error (exit code 2, before any API call) when the run would use the LLM; `--no-llm` (and runs that need no LLM) work without a key.
- Q: What if the key is rejected or the provider can't be reached? → A: Separate errors, each with its own message; no further LLM calls; the tables are still rendered; exit code 1.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - See which CI jobs failed, and whether it is new (Priority: P1)

For each configured `ci-status` section, `morning ci` shows one row per failed job since
that section's last run. Matrix siblings with the same failure collapse into one row.
Each row says whether the failure is new, or was seen in the previous run of the same
(workflow, branch). Fully green workflows appear as a one-line footer.

**Why this priority**: This is the core daily question, and rules alone can answer it.

**Independent Test**: Use the Mandrel reference config with fixtures of two consecutive
runs of one (workflow, branch). In the latest run, one job fails again, one job fails for
the first time, and one job is fixed.

**Acceptance Scenarios**:

1. **Given** a job that failed in both the latest and the previous run of its (workflow,
   branch), **When** I run `morning ci`, **Then** the row is marked "seen before".
2. **Given** a job that fails only in the latest run, **Then** it is marked "new".
3. **Given** a job that failed in both runs, but with different failure signatures,
   **Then** it is marked "seen before, different failure".
4. **Given** the same failure signature on two branches, or in two configured sections,
   **Then** it is analysed once and both rows reference the same result.
5. **Given** a run of a PR from a fork and `include-fork-prs` unset, **Then** the run is
   ignored.
6. **Given** `branches`, `workflows` or `events` filters in a section, **Then** only
   matching runs are considered.
7. **Given** no previous run of the section, **Then** the window is the last 24h.
   `--since` overrides the window.

---

### User Story 2 - See tracked and known issues and their status (Priority: P2)

For sections whose tracking strategy is `workflow-inputs`, each failed job links its
tracking issue. Each known issue referenced in the tracking issue's comments during its
current failure streak (since it was last reopened) is shown with a status: Fixed, Fix in progress, Being worked on, Needs
owner, or Closed (not planned). Sections with strategy `none` show no tracked issue.

**Why this priority**: It tells me what needs someone, but it builds on US1's rows.

**Independent Test**: Use a fixture tracking issue that references one closed issue, one
issue with an open PR, and one unassigned issue with no PR.

**Acceptance Scenarios**:

1. **Given** a referenced issue that is closed as completed, or whose closing PR is
   merged, **Then** its status is "Fixed".
2. **Given** an open referenced issue with an open PR that references or closes it,
   **Then** its status is "Fix in progress".
3. **Given** an open, unassigned referenced issue with no PR, **Then** its status is
   "Needs owner".
4. **Given** an open, assigned referenced issue with no PR, **Then** its status is
   "Being worked on".
5. **Given** a referenced issue closed as not planned, **Then** its status is
   "Closed (not planned)".

---

### User Story 3 - Get a root cause for failures nobody has seen yet (Priority: P3)

For failures whose signature matches nothing known, an LLM proposes a root cause (3
sentences at most), says whether the failure matches one of the candidate known issues,
and gives its confidence. It may read more log lines, and issues and files from the
section's `repo` and `related-repos`, through read-only tools.

**Why this priority**: This is the only part that needs an LLM, and it builds on US1 and
US2.

**Independent Test**: With mocked AI services, an unmatched signature gets exactly one
call. The same signature on a later run is served from the cache.

**Acceptance Scenarios**:

1. **Given** an unmatched signature, **When** I run `morning ci`, **Then** one LLM call
   is made and the row shows the root cause, any matched issue, and the confidence.
2. **Given** an LLM tool call for a job ID not fetched in this run, or for a repository
   outside the section's `repo` and `related-repos`, **Then** the call is refused and
   nothing is fetched.
3. **Given** `--no-llm`, **Then** the root cause column shows "not analysed".
4. **Given** more unmatched signatures than `llm.max-calls`, **Then** "new" failures are
   analysed first, then "seen before, different failure", then the rest (ties by section,
   then row order); the remaining rows show "not analysed (budget)", and a note says how
   many were skipped.

### Edge Cases

- `workflow-inputs` strategy, but neither the inputs job's log nor the failed job's own
  log has the configured keys: the tracked issue is shown as "none".
- A failed job matches none of the configured issue entries' job patterns: the tracked
  issue is shown as "none".
- A run is still in progress at the end of the window: the latest *completed* run is used.
- The latest run of a group was cancelled or skipped as a whole (for example superseded by
  a newer push, or a push that the workflow's `if:` skips): the latest completed run that
  was neither is used instead.
- A job log has expired (GitHub retention): a cached excerpt is used if
  there is one; otherwise the row is marked "log unavailable".
- The previous run of a group is weeks old (Weekly, Bi-weekly): it is still used for the
  comparison.
- The config names a repository the token cannot read: the section reports an error, and
  the other sections still run.

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: For each `ci-status` section, the system MUST consider every completed
  workflow run of the configured repository within the window, from the same repository
  unless `include-fork-prs` is set, after applying the optional `branches`, `workflows`
  and `events` filters.
- **FR-002**: The system MUST group runs by (workflow, branch), and compare each group's
  latest completed run with the previous completed run of the same group. A workflow is
  identified by its ID, not its name. Runs whose conclusion is `cancelled` or `skipped`
  are skipped for both.
- **FR-002a**: A job is failed if its conclusion is `failure` or `timed_out`. A
  `cancelled` job is not a failure: it gets no row, no signature and no LLM call. A group
  whose latest run has no failed jobs but at least one cancelled job is listed in the
  footer as "cancelled" (with the count), not as green.
- **FR-002b**: A failed job is "new" if no job with the same normalised name failed in
  the previous run; "seen before" if it did with the same signature; and "seen before,
  different failure" if it did with a different signature.
- **FR-003**: With the `workflow-inputs` strategy, the system MUST derive tracking issues
  from the configured input keys as the workflow **logs** them: first in the log of the
  configured inputs job under the failed job's prefix, then in the failed job's own log.
  Each configured key has its own issue repository (fixed, or read from another logged
  input) and optional job-name patterns. Jobs MUST be mapped to issues with the same
  job-name prefix rules as Mandrel's `quarkus-ecosystem-issue.java` (ADR-0009).
- **FR-004**: The system MUST classify each referenced known issue from its state,
  `stateReason`, assignees and linked PRs only (no labels):
  - closed as completed, or its closing PR is merged → **Fixed**;
  - closed as not planned → **Closed (not planned)**;
  - open, with an open PR that references or closes it → **Fix in progress**;
  - open, assigned, no open PR → **Being worked on**;
  - open, unassigned, no open PR → **Needs owner**;
  - closed as duplicate → **Closed (not planned)**;
  - a reference that is itself a PR → **PR open**, **PR merged** or **PR closed**.
- **FR-005**: The system MUST compute a normalised failure signature for each failed job,
  and match it deterministically before any LLM use.
- **FR-006**: The system MUST make at most one LLM call per unmatched signature, and cache
  the result by signature hash.
- **FR-006a**: LLM calls MUST stop at the per-run budget (`--max-llm-calls`, else
  `llm.max-calls`, else 15). Signatures
  are analysed in the priority order "new", then "seen before, different failure", then
  the rest, with ties broken by section, then row order. Unanalysed rows show "not
  analysed (budget)", and the output notes how many were skipped.
- **FR-006b**: If the run would use the LLM (a `ci-status` section is selected, no
  `--no-llm`, `llm.enabled` is true, and the budget is above 0) and no LLM key is
  configured, the system MUST exit with code 2 and a message naming the key and
  `--no-llm`, before any API call. Without those conditions a missing key MUST NOT matter.
- **FR-006c**: A rejected key, an unreachable provider, and any other LLM request failure
  MUST each be reported with its own message. After the first such error no further LLM
  call is made, affected rows show "not analysed (LLM error)", the tables are still
  rendered, and the exit code is 1.
- **FR-007**: Output MUST be grouped by section, with the columns Workflow/branch/run,
  Event, Job, New?, Tracked/known issues, Known issue status, and Root cause. Links MUST
  be clickable.

### Key Entities

- **CiStatusSection** (config): name, repo, filters, `include-fork-prs`, tracking
  (strategy, inputs job, issue entries of key, repo or repo key, and job patterns),
  `related-repos`.
- **RunGroup**: section, workflow, branch, latest run, previous run.
- **JobFailure**: job, run, signature hash, novelty (new, seen before, seen before with a
  different failure), tracking issue.
- **KnownIssue**: reference, title, state, assignees, linked PRs, status.
- **FailureSignature**: hash, excerpt, jobs where seen, matched issue, verdict.

## Success Criteria *(mandatory)*

### Measurable Outcomes

Measured with the graalvm/mandrel reference section:

- **SC-001**: A failure that recurs on consecutive days causes no LLM calls after its
  first analysis.
- **SC-002**: Known-issue status lookups take at most 2 GitHub GraphQL requests per
  section per run, however many issues are referenced.
- **SC-003**: `morning ci --no-llm` completes in under a minute on a typical day (about
  10 runs in the window).

## Assumptions

- "An open PR that references or closes it" (US2) can be fully seen only with a token that
  can read cross-reference events. With a fine-grained token, only PRs that *close* the
  issue are visible, so an issue that is only mentioned by an open PR may show "Being
  worked on" or "Needs owner". This is a documented limitation. For the same reason, issues
  that mention a tracking issue (cross-references *to* it) are not used as known issues:
  only references written in its comments are.
- Only the current failure streak of a tracking issue is read: the comments since it was
  last reopened (or since creation, if never reopened), at most the last 30. References
  from earlier streaks describe failures that have since been fixed.
- "Previous run" means the previous completed run of the same (workflow, branch),
  whatever event started it.
- Only GitHub Actions is supported. External CI systems reporting through statuses are
  out of scope for this section type.
