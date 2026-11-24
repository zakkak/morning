# Implementation Plan: Review candidates for configured interests

**Branch**: `003-review-candidates` | **Date**: 2026-11-24 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/003-review-candidates/spec.md` (clarified
2026-11-24)

## Summary

Deliver `morning reviews`. For each `review-candidates` section, it lists the repository's
open, non-draft PRs by other people that match the section's labels, path globs or title
keywords, or that ask for my review. It ranks them by a documented, configurable score. With
`--explain`, the top `explain-top` PRs each get a one-line note from the `fast` model.

**Technical approach** (see [research.md](research.md)):

1. **Scan:** a light GraphQL search of every PR (files, labels, size, review requests), in
   pages of 50. Richer pages time out on GitHub (R1).
2. **Match** locally: git-style path globs (R3) and interest rules (R4). PRs over 100 files
   are flagged "too big" and get no path match.
3. **Details:** one `nodes(ids:)` request per 100 matching PRs (CI state, mergeable, review
   decision, my latest review).
4. **My reviews:** hide a PR when my latest opinionated review is on the head commit. List it
   as "re-review" when there are newer commits since (R5).
5. **Score and sort** (R6). Then, with `--explain`, run cached hint calls within the shared
   run budget (R7).

## Technical Context

**Language/Version**: Java 25

**Primary Dependencies**: no new ones. Quarkus 3.40.1.2, `quarkus-picocli`,
`quarkus-smallrye-graphql-client`, Jackson YAML, `quarkus-hibernate-validator`, and
`quarkus-langchain4j-anthropic` (the named `fast` model, already configured in 002).

**Storage**: the 002 cache, plus one kind, `llm/review-hint`. No saved state.

**Testing**: unchanged (`quarkus-junit`, WireMock 3.13.2, ArchUnit 1.5.1, graphql-java).
`ReviewsCommandTest` is a `@QuarkusMainTest` with WireMock GraphQL and Anthropic stubs.

**Target Platform**: Linux and macOS, JVM

**Project Type**: CLI

**Performance Goals**: at most about 11 GraphQL requests for 500 open PRs (SC-001, amended).
About 35 s for quarkusio/quarkus today, because search pages are sequential.

**Constraints**:

- read-only;
- the hint call has no tools and gets only redacted, already-fetched data;
- no network in tests;
- nothing user-specific in `src/main`.

**Scale/Scope**: 1–3 sections. About 370 PRs per section, with about 12 matching.

No `NEEDS CLARIFICATION` remains.

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| Principle / constraint | How this plan complies | Status |
|---|---|---|
| I. Deterministic first | Matching, my-review rules, scoring and sorting are code. The only LLM use is the optional `--explain` note, which the spec names (US2): summarising what a PR is about, given the reader's interests, needs judgement. | ✅ |
| II. LLM isolation | Credentials: no new path to tokens. The hint call has **no tools**, gets only fetched data, and every string is redacted. The prompt says the title and body are untrusted. Each call is independent, with a fresh memory, and returns a record. **Interpretation to confirm:** a hint is a reading pointer, not a verdict, so it has no confidence level. It is labelled as LLM output instead (R7). | ✅ (confirm R7) |
| III. Read-only | Two new named query documents, schema-validated, with no mutations. The search string is built from the validated `repo` only, passed as a variable. No hub4j use. The ArchUnit rules are unchanged and still apply. | ✅ |
| IV. Token frugality | Title, a 2 KB body excerpt and the matching paths, never diffs. Hints are cached by head commit and inputs. Off by default. Usage is reported. | ✅ |
| V. Offline, `--no-llm` | `reviews` needs no LLM unless `--explain` is given. `--explain --no-llm` shows "not analysed". All tests use WireMock. | ✅ |
| VI. Simplicity, reuse | Reuses `GraphQLQueries`, `Table` and the renderers, `CacheStore`, `SecretPatterns`, `LlmKeyCheck`, the 002 error classification, and 001's `Mergeable`, `ReviewDecision` and `RollupState`. `PathGlob` is new because neither `ci.Globs` nor the JDK `glob:` matcher has git semantics (R3). No new dependency. | ✅ |
| Configuration constraint | New fields are interests, weights and `explain-top`. They widen nothing but read scope, and nothing enables writes. The secret check still applies. | ✅ |
| Secrets, TLS, logging | Unchanged. The retry (R2) logs nothing beyond the status line. | ✅ |

**Post-design re-check (after Phase 1):** ✅ No violations. Nothing cross-cutting needs an ADR:
- the GraphQL retry (R2) is local to `GraphQLQueries`, and mirrors the hub4j connector;
- moving `LlmError` and `LlmUsage` to `llm` is a refactor, not a decision.

## Project Structure

### Documentation (this feature)

```text
specs/003-review-candidates/
├── spec.md
├── plan.md              # this file
├── research.md          # Phase 0
├── data-model.md        # Phase 1
├── quickstart.md        # Phase 1
├── contracts/
│   ├── cli.md           # `reviews`, `--explain`, output layout
│   ├── config.md        # review-candidates schema and errors
│   ├── graphql.md       # review-scan, review-details
│   ├── output-json.md   # schema "morning.review-candidates/1"
│   └── llm.md           # hint call
└── tasks.md             # Phase 2 (speckit-tasks)
```

### Source Code (repository root)

```text
src/main/java/net/zakkak/morning/
├── cli/            # + ReviewsCommand; MorningCommand: --explain; GlobalOptions.explain;
│                   #   SectionRunner runs review-candidates (PLANNED loses it); LlmKeyCheck.needed
│                   #   is true for reviews only with --explain
├── config/         # ReviewCandidatesSection: + explainTop; ConfigLoader: no-interests, weight keys,
│                   #   explain-top range, glob checks
├── github/         # Query: + REVIEW_SCAN, REVIEW_DETAILS; GraphQLQueries: 502/503/504 retry (R2)
├── reviews/        # ReviewCandidatesFetcher (scan pages, details chunks), PathGlob, InterestMatcher,
│                   #   MyReviews, Weights, Scorer, ReviewHintService (budget, cache, errors),
│                   #   ReviewCandidatesRunner, records (data-model)
├── llm/            # + ReviewHinter, ReviewHintAnalyst, LangChainReviewHintAnalyst, ReviewHintInput,
│                   #   ReviewHint; LlmError, LlmUsage, LlmErrors.classify moved here from ci
├── cache/          # Kind.REVIEW_HINT; Entries.HintEntry
└── render/         # ReviewCandidatesView; Tty/Markdown/Json renderer overloads
src/main/resources/
├── graphql/        # + review-scan.graphql, review-details.graphql
└── prompts/        # + review-hint-system.txt, review-hint-user.txt
src/test/java/net/zakkak/morning/
├── reviews/        # PathGlobTest, InterestMatcherTest, MyReviewsTest, ScorerTest, ReviewHintServiceTest
├── github/         # GraphQLQueriesTest: retry on 502, not on 401
├── config/         # ConfigLoaderTest: review-candidates cases
└── cli/            # ReviewsCommandTest (@QuarkusMainTest + WireMock GraphQL/Anthropic)
src/test/resources/
├── fixtures/review-candidates/   # scan pages, details, anthropic hint responses, README
└── config/                       # reviews-e2e.yaml, reviews-bad-*.yaml
examples/zakkak.yaml              # unchanged (explain-top defaults to 5)
```

**Structure Decision**: a single module, as before. The new feature package is `reviews`. The
paging test for "over 300 PRs" generates its scan pages in test code. Hand-written fixtures
cover the scenarios.

## Delivery order (input for speckit-tasks)

Tests come with each step.

1. **Shared changes:**
   - `GraphQLQueries` retry (R2), with a zero backoff in tests;
   - move `LlmError`, `LlmUsage` and the classification to `llm` (`./mvnw verify` stays green;
     no behaviour change).
2. **Config (US1):** `explainTop`, validation (no interests, weight keys and values,
   `explain-top`, globs), ConfigLoader tests.
3. **Matching (US1):** `PathGlob` (every reference glob, both ways), `InterestMatcher` (labels,
   paths, keywords, review requested, too big, reasons order).
4. **Fetch (US1):** the two documents, `Query` entries, the schema test, and
   `ReviewCandidatesFetcher` (search string, paging, the 1,000 warning, details in chunks of
   100).
5. **Rank (US1):** `MyReviews` (hide or re-review), `Weights`, `Scorer` (each weight, the
   overrides, the order with its tie-breaks).
6. **CLI and render (US1):** `ReviewsCommand`, the `all` and `SectionRunner` dispatch,
   `ReviewCandidatesView`, the tty, md and json renderers, and `ReviewsCommandTest` for
   scenarios 1–8, the edge cases and SC-001 (MVP checkpoint).
7. **Explain (US2):** `--explain`, the `LlmKeyCheck` rule, `ReviewHintAnalyst`, prompts,
   `ReviewHintService` (top N, cache, shared budget after root causes, errors), `bodyText` via
   `$withBody`. Tests: exactly N calls, none without the flag, a fully cached second run,
   `--no-llm`, the sentinels.
8. **Close-out:**
   - `docs/architecture.md`: Implemented column, access table (`review-scan`,
     `review-details` replace `reviews-candidates.graphql`), cache table, CLI, and a "Review
     candidates analysis" section;
   - `ROADMAP.md`: 002 done, merged 2026-11-24; 003 status;
   - `AGENTS.md` lessons: the GraphQL page timeout; search excluding drafts and mine;
     git-style globs;
   - the live quickstart run, with numbers recorded in research.

## Spec alignment notes

Applied to `spec.md` on 2026-11-24 from the maintainer's answers:

- **Edge case, over 100 files:** no further file fetch and no path matching. Flag "too big".
- **SC-001:** about 5 → at most about 11 requests for 500 PRs (R1).
- **Scenario 5** widened to "approves or requests changes, with no newer commits". New
  **scenario 6** "re-review", and a `re-review` weight in FR-003.
- **US2:** N is the section's `explain-top`, default 5.

Open points that are not spec changes:

- **Keyword reason:** shows the matched word, `keyword: <word>` (R4).
- **Team review requests** don't count as "requested from me" (R4).

## Complexity Tracking

No constitution violations to justify.
