# Feature Specification: Review candidates for configured interests

**Feature Branch**: `003-review-candidates`

**Created**: 2026-11-13

**Status**: Approved (2026-11-24)

**Input**: User description, from the original `morning` skill: "Go through the open
Quarkus PRs and find any I could review (my expertise is in native-image, Mandrel and
GraalVM). Sort based on what can be unblocked faster."

This is generalised to a `review-candidates` section type. Each section names a
repository and the interests (labels, path globs, title keywords) that make a PR relevant
to the user (ADR-0008). The reference configuration is the quarkusio/quarkus native-image
section in `examples/zakkak.yaml`.

## Clarifications

### Session 2026-11-24

- Q: A PR changes more than 100 files (one GraphQL page). How are `paths` matched? → A:
  Don't fetch the rest of its files. Skip `paths` matching for it and flag it "too big". It
  is still listed when a label, keyword or review request matches. (Live, 2026-11-24: 4 of
  371 open non-draft quarkusio/quarkus PRs, 128–357 files.)
- Q: A 100-PR page with files and review data takes 6–9 s and can hit GitHub's ~10 s limit
  (HTTP 502); CI state and `reviewDecision` in the same page time out even at 50 PRs. What
  does SC-001 become? → A: at most about 11 requests for 500 open PRs (scan in pages of 50,
  then one details request per 100 matches).
- Q: How do my own earlier reviews count? → A: if my latest approving or changes-requesting
  review is on the current head commit, the PR is hidden (it is the author's turn). If there
  are newer commits since that review, the PR is listed with "re-review" as a reason and gets
  the `re-review` weight.
- Q: How many PRs does `--explain` cover? → A: the section's `explain-top`, default 5.

### Session 2026-11-25

- Q: After the first live run, the notes said how to do the review. What should they say? → A:
  a short description of what the PR does, and why it is a priority. The LLM writes only the
  description. The priority comes from the PR's score terms, rendered by code, so it is never
  invented (Principle I).
- Q: Can the Why column read like a reason the review would be quick ("CI green, review requested
  from you, no other reviews")? → A: yes. Code writes these facts, always, with no LLM. With
  `--explain`, the LLM adds one short clause the facts can't give (for example "the red Kubernetes
  job is likely unrelated"), from recent comments, failing checks and the body, with its confidence.
  This replaces the summary and Priority line above. The relevance reasons move to a Matches column.
- Q: How are PRs that wait on their authors handled? → A: a PR is waiting on its author when my
  latest review or comment is newer than its head commit. Such PRs are listed in one footer line,
  "Blocked on their authors: #N (you requested changes), …".

## User Scenarios & Testing *(mandatory)*

### User Story 1 - A ranked list of relevant PRs per configured interest (Priority: P1)

For each `review-candidates` section, `morning reviews` lists the repository's open,
non-draft PRs that are not authored by me and that match the section's interests. They
are ranked by how quickly my review could unblock them.

**Why this priority**: This is the core value, and it needs no LLM.

**Independent Test**: Use fixture pages and the Quarkus reference config. The pages hold
PRs that are relevant by label, by path, by keyword and by review request, plus irrelevant
ones. Check the filtering and the order.

**Acceptance Scenarios**:

1. **Given** a PR with one of the section's `labels`, **Then** it is listed, with "label:
   <name>" as the reason.
2. **Given** a PR changing a file that matches one of the section's `paths`, **Then** it
   is listed, with the matching path as the reason.
3. **Given** a PR whose title contains one of the section's `title-keywords`, **Then** it
   is listed, with "keyword: <word>" as the reason.
4. **Given** a PR where my review is requested, **Then** it is listed and ranked higher,
   even if no interest matches.
5. **Given** a PR where my latest review or comment is newer than its head commit, **Then** it is
   not in the table, but in the "Blocked on their authors" line, with the reason ("you requested
   changes", "you approved" or "you commented").
6. **Given** a PR whose latest approving or changes-requesting review by me is older than its
   head commit, **Then** it is listed with "re-review" as a reason, and ranked higher.
7. **Given** two relevant PRs that differ only in CI state, **Then** the green one ranks
   higher.
8. **Given** custom `weights` in the section, **Then** the scores use them.

---

### User Story 2 - A judgement clause per PR (Priority: P3)

With `--explain`, each of the top N PRs (the section's `explain-top`, default 5) gets one short
LLM clause under its Why facts, with its confidence: something the facts can't say that changes
how quickly I can act. For example, a failing check that looks unrelated to the change, an open
question in the comments, or another reviewer better placed for part of it. A rule can't do this:
it needs reading comments, check names and the description (Principle I).

**Why this priority**: Nice to have. Costs tokens. Off by default.

**Independent Test**: With mocked AI services, `--explain` makes exactly N calls and shows
N notes. Without the flag, no calls are made.

### Edge Cases

- The repository has more than 300 open PRs: all are scanned through paging.
- More than 1,000 open non-draft PRs: GitHub search returns at most 1,000, so the oldest
  1,000 are scanned and a warning says so.
- A PR changes more than 100 files: its files are not fetched beyond the first page and
  `paths` are not matched against it. It can still be listed by label, keyword or review
  request, and is then flagged "too big".
- A section has no `labels`, `paths` or `title-keywords`: config error, "section has no
  interests"; only PRs requesting my review would otherwise match.

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: For each `review-candidates` section, the system MUST scan all of the
  repository's open, non-draft PRs not authored by me.
- **FR-002**: Relevance MUST come only from the section's `labels`, `paths` (globs) and
  `title-keywords`, plus review requests addressed to me. None of these may be hardcoded.
- **FR-003**: Ranking MUST use a documented, deterministic score. The default weights are:
  review requested from me (++), re-review after newer commits (++), CI green (+), at least one approval and waiting for more
  (+), small size (+), mergeable (+), age (slight +), and a penalty for configurable "on
  hold" labels (−). Every weight can be overridden per section.
- **FR-004**: Output MUST be grouped by section. Each row MUST show the PR, title, size, why
  my review could be quick (facts: review request or re-review, CI state, other reviews,
  conflicts, on hold, stalled), the matching interests, and the score.

## Success Criteria *(mandatory)*

### Measurable Outcomes

Measured with the quarkusio/quarkus reference section:

- **SC-001**: A full scan takes at most about 11 GitHub GraphQL requests for 500 open PRs.
- **SC-002**: After tuning, the maintainer judges at least 80% of listed PRs relevant over
  two weeks of use.

## Assumptions

- Reference interests, to be tuned with real data:
  - labels: `area/native-image`, `area/mandrel`;
  - paths: `**/graal/**`, `**/*Substitution*.java`, `**/nativeimage/**`,
    `core/deployment/**/pkg/steps/Native*`, `integration-tests/**/native*`,
    `**/*.native.*`, `**/reflect-config*.json`;
  - "on hold" labels: `triage/needs-rebase`, `triage/on-ice`.
