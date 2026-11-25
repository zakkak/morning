---
description: "Task list for 003-review-candidates"
---

# Tasks: Review candidates for configured interests

**Input**: `specs/003-review-candidates/` (plan.md, spec.md, research.md, data-model.md,
contracts/, quickstart.md)

**Tests**: requested. They cover the spec's independent tests, SC-001, and the constitution's
definition of done (GraphQL schema check, sentinel checks). Each step's tests come with it.

**Scope**: US1 (P1), US2 (P3). US2 builds on US1's ranked rows.

Paths are relative to the repository root:

- `M` = `src/main/java/net/zakkak/morning`
- `T` = `src/test/java/net/zakkak/morning`
- `R` = `src/main/resources`
- `F` = `src/test/resources/fixtures/review-candidates`

Fixture shapes come from the live responses of 2026-11-24 (research R1, R8). They are
hand-written and sanitised: no tokens, and only public logins. The viewer is `zakkak`.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: can run in parallel (different files, no dependency on an incomplete task)
- **[Story]**: US1 or US2

---

## Phase 1: Setup (shared changes, no behaviour change for 001/002)

- [X] T001 [P] GraphQL retry (research R2) in `M/github/GraphQLQueries.java`:
  - retry 502, 503 and 504 up to 2 times, sleeping `backoff × attempt` (1 s, then 2 s);
  - count each attempt in `requests()`;
  - read the status from the client exception's message (`Code=502` and so on, as `brief()` does for 401);
  - the backoff is a package-private constructor argument; the producer passes 1 s.

  Don't retry on 401, GraphQL errors, or "no data". Log nothing beyond the existing status line.
  Check in T002 how the SmallRye client surfaces GitHub's HTML 502 (exception type and message). If the message has no `Code=`, detect it from the exception type instead. Never retry when a 200 failed to parse.
- [X] T002 [P] Test T001 in `T/github/GraphQLRetryTest.java` (a new class: it needs a WireMock per test), with WireMock scenarios and a zero backoff:
  - 502, then 200 → success, `requests() == 2`;
  - 502 three times → `GitHubException`, `requests() == 3`;
  - 401 → no retry, `requests() == 1`, and the message still has "(check the GitHub token)".
- [X] T003 Move `LlmError` and `LlmUsage` from `M/ci/` to `M/llm/`, unchanged. Move `RootCauseService.classify` and its private helpers (`statusOf`, `isVertxConnectionFailure`, `describe`) into a new `public final class LlmErrors` in `M/llm/LlmErrors.java`, with `public static LlmError classify(Throwable)`. Update every import in `M/` and `T/`. JSON output stays byte-identical (`CiCommandTest` passes unchanged).
- [X] T004 `./mvnw verify` passes, and `ReadOnlyBoundaryTest` is unchanged and green.

---

## Phase 2: Foundational (blocks US1 and US2)

### Configuration (contracts/config.md, data-model.md)

- [X] T005 [P] Config fixtures in `src/test/resources/config/`:
  - `reviews-e2e.yaml`: one section, `repo: quarkusio/quarkus`, the reference `labels`, `paths` and `on-hold-labels` from `examples/zakkak.yaml`, plus `title-keywords: [mandrel]`;
  - `reviews-bad-no-interests.yaml`: only `repo`;
  - `reviews-bad-weight-key.yaml`: `weights: {ci-gren: 2}`;
  - `reviews-bad-explain-top.yaml`: `explain-top: 0`;
  - `reviews-bad-glob.yaml`: `paths: [""]`;
  - `reviews-weights.yaml`: `weights: {ci-green: 10, on-hold: -5}`, `explain-top: 2`.
- [X] T006 [P] Add `Integer explainTop` (YAML `explain-top`) to `M/config/ReviewCandidatesSection.java`:
  - "optional, default 5, 1–20" (`@Min(1) @Max(20)`, message `must be between 1 and 20`);
  - default it to 5 in the compact constructor;
  - default null `labels`, `paths`, `titleKeywords`, `onHoldLabels`, `relatedRepos` to `List.of()`, and `weights` to `Map.of()`.

  Update the Javadoc: no longer "parsed now".
- [X] T007 Validation in `M/config/ConfigLoader.java`, next to the existing per-type checks. Messages are quoted from contracts/config.md:
  - no `labels`, `paths` or `title-keywords` → `morning.sections[i]: section has no interests`;
  - weight key not in `reviews.Weights.KEYS` → `morning.sections[i].weights.<key>: unknown weight; expected one of: review-requested, re-review, ci-green, approved-awaiting-more, small, mergeable, age, on-hold`;
  - a NaN or infinite value → `….weights.<key>: must be a finite number`;
  - blank `paths[j]` or a glob `PathGlob.compile` rejects → `morning.sections[i].paths[j]: invalid glob`;
  - a blank `title-keywords[j]` → `…title-keywords[j]: must not be blank`.

  Depends on T006, T010, T012.
- [X] T008 Tests in `T/config/ConfigLoaderTest.java`: each T005 bad fixture gives exactly its message and path; `reviews-e2e.yaml` and `examples/zakkak.yaml` load, with `explainTop() == 5`; `reviews-weights.yaml` gives `explainTop() == 2`.

### Records and weights (data-model.md)

- [X] T009 [P] Records in `M/reviews/`, with fields exactly as in data-model.md:
  - `ScannedPr`, `Scan`, `PrDetails`, `OpinionatedReview`, `ReviewState` (`APPROVED`, `CHANGES_REQUESTED`);
  - `Reason` (`Kind`: `REVIEW_REQUESTED`, `RE_REVIEW`, `LABEL`, `PATH`, `KEYWORD`);
  - `Match`, `CiState` (`GREEN`, `FAILING`, `PENDING`, `NONE`), `ScoreTerm`, `Candidate`;
  - `Hint` (`State`: `ANALYSED`, `CACHED`, `NOT_ANALYSED`, `BUDGET`, `LLM_ERROR`), `ReviewCandidatesReport`.

  Reuse `prs.Mergeable`, `prs.ReviewDecision`, `prs.RollupState` and `llm.LlmUsage`. If one of the `prs` enums is package-private, make it public.
- [X] T010 [P] `M/reviews/Weights.java`: a record of eight doubles, with `KEYS` in R6 order (`review-requested`, `re-review`, `ci-green`, `approved-awaiting-more`, `small`, `mergeable`, `age`, `on-hold`) and `DEFAULTS` = 4, 4, 2, 1, 1, 1, 1, −3. `static Weights of(Map<String, Double>)` overlays a section's map on the defaults and rejects unknown keys with `IllegalArgumentException(key)`. `double get(String key)`.

---

## Phase 3: User Story 1 – A ranked list of relevant PRs (P1) 🎯 MVP

**Goal**: `morning reviews` lists each section's relevant PRs, ranked by the R6 score, with
reasons, size, CI, reviews and score (FR-001–FR-004).

**Independent test**: `ReviewsCommandTest` against WireMock fixtures with PRs relevant by label,
path, keyword and review request, plus irrelevant ones. It checks the filtering, hiding, order
and request count.

### Tests (write first)

- [X] T011 [P] [US1] `T/reviews/PathGlobTest.java` (research R3):
  - `**/graal/**` matches `graal/A.java` and `x/y/graal/z/B.java`, not `graalvm/A.java`;
  - `**/*Substitution*.java` matches `a/b/FooSubstitutions.java`, not `a/Substitution.txt`;
  - `core/deployment/**/pkg/steps/Native*` matches `core/deployment/src/main/java/io/quarkus/deployment/pkg/steps/NativeImageBuildStep.java`, not `…/steps/Native/x.java`;
  - `integration-tests/**/native*` matches `integration-tests/main/native-image.properties`;
  - `**/*.native.*` matches `a/application.native.properties`;
  - `**/reflect-config*.json` matches `reflect-config.json` at the root;
  - `?` doesn't match `/`, and the match is case-sensitive;
  - `compile("")` throws `IllegalArgumentException`.
- [X] T012 [P] [US1] `M/reviews/PathGlob.java`: `static PathGlob compile(String)` and `boolean matches(String path)`, translated once to a `Pattern`:
  - `**/` → `(?:.*/)?`;
  - a trailing `/**` → `/.*`;
  - another `**` → `.*`;
  - `*` → `[^/]*`;
  - `?` → `[^/]`;
  - everything else is quoted.

  A blank glob throws `IllegalArgumentException`.
- [X] T013 [P] [US1] `T/reviews/InterestMatcherTest.java` (research R4), on hand-built `ScannedPr`s:
  - a label match, case-insensitive (`Area/Native-Image`) → `LABEL area/native-image`;
  - a path match → `PATH <first matching glob>`, with every matching file in `matchingPaths`;
  - a keyword (`MANDREL` in the title) → `KEYWORD mandrel`;
  - the viewer among `requestedUsers` → `REVIEW_REQUESTED`, first in `reasons`;
  - no match → empty;
  - `changedFiles == 101` with a path-matching file → no `PATH` reason and `tooBig == true`. With a label too, it is listed with `LABEL` and `tooBig`;
  - reasons order: `REVIEW_REQUESTED`, then `LABEL`, `PATH`, `KEYWORD`, in config order.
- [X] T014 [P] [US1] `T/reviews/MyReviewsTest.java` (research R5):
  - my `APPROVED` on `headOid` → hidden;
  - my `CHANGES_REQUESTED` on `headOid` → hidden;
  - my `CHANGES_REQUESTED` on an older OID → kept, with `RE_REVIEW` inserted after `REVIEW_REQUESTED`;
  - only someone else's reviews → kept, with no `RE_REVIEW`;
  - `approvals` counts others' `APPROVED` only.
- [X] T015 [P] [US1] `T/reviews/ScorerTest.java` (research R6), with a fixed clock:
  - each weight alone gives exactly its term (age: 15 days → 0.5; 45 days → 1.0);
  - `small` means additions + deletions ≤ 200 and not too big; 201 → 0;
  - `mergeable` scores only for `MERGEABLE`, not `UNKNOWN`;
  - `approved-awaiting-more` needs one approval and `REVIEW_REQUIRED`;
  - `on-hold` from `onHoldLabels`, case-insensitive;
  - `Weights.of({ci-green: 10})` changes only that term (scenario 8);
  - two PRs identical except that one has `REVIEW_REQUESTED` → the requested one ranks first, and its score is exactly `review-requested` higher (scenario 4);
  - two PRs that differ only in CI → green first (scenario 7);
  - ties → older `createdAt` first, then lower number;
  - CI state mapping: `SUCCESS` → `GREEN`, `FAILURE`/`ERROR` → `FAILING`, `PENDING`/`EXPECTED` → `PENDING`, null → `NONE`.
- [X] T016 [P] [US1] Fixtures in `F/`, following contracts/graphql.md response shapes:
  - `scan-page-1.json`: `viewer.login = zakkak`, `issueCount: 9`, `hasNextPage: true`, with:
    - #101, label `area/native-image`;
    - #102, a path under `**/graal/**`;
    - #103, title "Bump Mandrel to 25.0.1";
    - #104, `requestedUsers` `zakkak`, no interest match;
    - #105, irrelevant;
  - `scan-page-2.json`: `hasNextPage: false`, with:
    - #106, label `area/native-image` plus `triage/on-ice`;
    - #107, `changedFiles: 300`, path match only → not listed;
    - #108, a path match, approved by me on head → hidden;
    - #109, a path match, changes requested by me on an older commit → re-review;
  - `details.json`: `nodes` for 101, 102, 103, 104, 106, 108 and 109, with varied `mergeable`, `reviewDecision`, rollup and reviews. Make #101 and #102 differ only in CI (#101 green). No `bodyText`;
  - `README.md`: what each PR exercises, and the expected order.
- [X] T017 [US1] `T/cli/ReviewsCommandTest.java`, a `@QuarkusMainTest` following `PrsCommandTest`: WireMock started in the test, its URL passed as a system property, and GraphQL stubs matched on `operationName` (`ReviewScan` by the `after` variable, `ReviewDetails`). It runs `--config reviews-e2e.yaml reviews --format json` and asserts:
  - scenarios 1–6 by number, reason kind and detail;
  - #104 (review requested, no interest match) is listed, with `REVIEW_REQUESTED` as its only reason;
  - #105 and #107 absent, #108 absent with `hiddenReviewed == 1`, #109 has `RE_REVIEW`;
  - #101 before #102 (scenario 7);
  - `scanned == 9`, and `apiRequests.graphql == 3` (2 scan + 1 details);
  - the scan request's `q` variable equals `repo:quarkusio/quarkus is:pr is:open -is:draft -author:@me archived:false sort:created-asc`;
  - the details request sends `withBody: false` and exactly the 7 matching IDs;
  - no LLM request is made, and no `QUARKUS_LANGCHAIN4J_ANTHROPIC_API_KEY` is needed;
  - the `GITHUB_TOKEN` sentinel appears only in the `Authorization` header.

  Also:
  - `reviews-weights.yaml` changes the scores (scenario 8);
  - `--format md` prints the contracts/cli.md header, `too big`, the Hidden footer, and `No PRs match the section's interests.` when nothing matches;
  - a 403 on `ReviewScan` gives `morning: section "…": …` and exit 1.
- [X] T018 [US1] In `ReviewsCommandTest`, paging and limits:
  - 7 generated scan pages of 50 (`issueCount: 320`, built in test code with one path match per page) → `scanned == 320`, `apiRequests.graphql == 8`, which is SC-001's shape;
  - 110 matches → two `ReviewDetails` requests (100 + 10);
  - `issueCount: 1200` → the warning `more than 1,000 open PRs: only the oldest 1,000 were scanned`.

### Implementation

- [X] T019 [P] [US1] `R/graphql/review-scan.graphql` and `R/graphql/review-details.graphql`, copied from contracts/graphql.md. Add `REVIEW_SCAN("review-scan", "ReviewScan")` and `REVIEW_DETAILS("review-details", "ReviewDetails")` to `M/github/Query.java`. `GraphQLDocumentsTest` validates both against the vendored schema. If a field isn't in `schema.docs.graphql`, stop and report; don't edit the schema by hand.
- [X] T020 [US1] `M/reviews/ReviewCandidatesFetcher.java` (`@ApplicationScoped`):
  - `Scan scan(ReviewCandidatesSection, GraphQLQueries)`:
    - builds `q` from `repo` only;
    - pages with `after` while `hasNextPage` and fewer than 1,000 PRs have been read;
    - maps nodes to `ScannedPr`, keeping only `User` logins from `reviewRequests`;
    - skips non-`PullRequest` nodes;
  - `List<PrDetails> details(List<String> ids, boolean withBody, GraphQLQueries)`:
    - chunks of at most 100 IDs;
    - always sends `withBody`;
    - keeps only `APPROVED` and `CHANGES_REQUESTED` from `latestOpinionatedReviews`;
    - a null rollup means no checks.
- [X] T021 [P] [US1] `M/reviews/InterestMatcher.java`: `Optional<Match> match(ScannedPr, ReviewCandidatesSection, String viewer)`, per research R4 and T013. The `PathGlob`s are compiled once per section.
- [X] T022 [P] [US1] `M/reviews/MyReviews.java`: `static Verdict apply(Match, PrDetails, String viewer)` returning a record `Verdict(boolean hidden, List<Reason> reasons, int approvals)` (reasons with `RE_REVIEW` inserted when due), per research R5 and T014. The record is in data-model.md.
- [X] T023 [P] [US1] `M/reviews/Scorer.java`: `score(...)` gives `double score` and the non-zero `List<ScoreTerm>` in `Weights.KEYS` order. `Comparator<Candidate> ORDER` sorts by score descending, then `createdAt` ascending, then number ascending. `CiState of(RollupState)`. Constant `SMALL_LINES = 200`, and age capped at 30 days, using the injected `Clock`.
- [X] T024 [US1] `M/reviews/ReviewCandidatesRunner.java`: scan, then match, then details for the matches (`withBody` from the caller), then my reviews, then score and sort. Builds `ReviewCandidatesReport`, with `graphqlRequests` as the delta of `GraphQLQueries.requests()` across the section, the warnings, and `llm = null`.
- [X] T025 [P] [US1] `M/render/ReviewCandidatesView.java`, the table from contracts/cli.md:
  - headers `PR`, `Title`, `Why`, `Size`, `CI`, `Approvals`, `Score`;
  - `Why`: one reason per line, rendered as `review requested`, `re-review`, `label: <x>`, the glob, `keyword: <x>`;
  - `Size`: `+a −d, n file(s)` or `too big (n files)`;
  - `Approvals`: `changes requested` when `reviewDecision` is `CHANGES_REQUESTED`, else `<n> approval(s)`, else `—`;
  - `Score`: one decimal;
  - heading `<section>: <repo>, <listed> of <scanned> open PRs`;
  - footer `Hidden: <n> PR(s) whose latest commit you already reviewed`, then the warnings.
- [X] T026 [US1] Renderer overloads for `ReviewCandidatesReport`:
  - `M/render/TtyRenderer.java` and `M/render/MarkdownRenderer.java`, with the empty case `No PRs match the section's interests.`;
  - `M/render/JsonRenderer.java`, with `REVIEWS_SCHEMA = "morning.review-candidates/1"` and fields exactly as in contracts/output-json.md (`hint: null`, `llm: null` in US1).
- [X] T027 [US1] CLI wiring:
  - `M/cli/ReviewsCommand.java` (`reviews`, like `CiCommand`), registered in `M/cli/MorningCommand.java` subcommands;
  - `M/cli/SectionRunner.java`: run `ReviewCandidatesSection` (remove it from `PLANNED`), render each report in config order, and handle a `GitHubException` per section as for the others;
  - update `AllCommand`'s Javadoc.
- [X] T028 [US1] `./mvnw verify` is green. **MVP checkpoint:** run the live quickstart (`reviews`, no `--explain`) and compare with research R8 (≤ 11 requests, #58418 hidden, #58198, #58420 and #58425 re-review). Record any difference in research before continuing.

---

## Phase 4: User Story 2 – A one-line hint per PR (P3)

**Goal**: with `--explain`, the top `explain-top` PRs of each section get a cached one-line `fast`
note (research R7, contracts/llm.md).

**Independent test**: with the Anthropic API stubbed in WireMock:
- `--explain` makes exactly N calls and shows N notes;
- without the flag, no calls are made;
- a second run makes no call.

### Tests (write first)

- [X] T029 [P] [US2] `F/anthropic/hint.json`: an Anthropic Messages response whose structured output is `{"note": "Check the new substitution in NettySubstitutions against the GraalVM 25 API."}`. Add `F/anthropic/README.md`. Add `bodyText` to `details.json` variants, as `F/details-with-body.json`: one body containing a fake `ghp_` token, which must be redacted.
- [X] T030 [P] [US2] `T/reviews/ReviewHintServiceTest.java`, with a fake `ReviewHintAnalyst` and a temp `CacheStore`:
  - only the top `explain-top` get calls;
  - rows below get `hint == null`;
  - a cache hit → `CACHED`, no call, no budget used;
  - budget 1 with 2 rows → second row `BUDGET`;
  - the first exception → `LLM_ERROR` for that and every later row, one `LlmError`, no more calls;
  - a note over 160 characters or on several lines → trimmed to one line of 160;
  - the input is redacted (no `ghp_…`), the body excerpt is ≤ 2 KB, and there are ≤ 30 paths;
  - the cache key changes with `headOid`, the body, the interests, the model and `PROMPT_VERSION`.
- [X] T031 [US2] In `ReviewsCommandTest`, with `quarkus.langchain4j.anthropic.base-url` set to WireMock (AGENTS.md lesson) and a temp cache dir:
  - `reviews --explain` with `reviews-weights.yaml` (`explain-top: 2`) → exactly 2 Anthropic requests, 2 notes in json `hint.text`, and `llm.calls == 2`. The details request sends `withBody: true`;
  - running it again → 0 Anthropic requests and `llm.cachedHits == 2`;
  - `reviews` without `--explain` → 0 Anthropic requests, `hint == null`, no key needed;
  - `--explain --no-llm` → `not analysed` in the LLM note column, and 0 requests;
  - `--explain` with no key env → exit 2 and `LLM API key not found…`;
  - Anthropic 500 → the table is printed, stderr has one `LLM request failed…`, exit 1;
  - neither the GitHub token sentinel nor the LLM key sentinel appears in any request body or output, and no `ghp_` from the body reaches Anthropic;
  - each Anthropic request body has exactly one user message (fresh memory, like `CiCommandTest`).

### Implementation

- [X] T032 [P] [US2] `--explain`:
  - `M/cli/MorningCommand.java`: an inherited boolean option, with description `reviews only: a one-line LLM note for each section's top explain-top PRs.`;
  - `M/cli/GlobalOptions.java`: a `boolean explain` component. Keep the 001 convenience constructor, which passes `false`.
- [X] T033 [P] [US2] `M/cli/LlmKeyCheck.java`: `needed` gets an `explain` argument, and is also true when `explain` and any `ReviewCandidatesSection` is selected. Update its callers and `T/cli/LlmKeyCheckTest.java` (a reviews section without explain → not needed; with explain → needed).
- [X] T034 [P] [US2] LLM types in `M/llm/`:
  - `ReviewHint(note)` with `@Description` as in data-model.md;
  - `ReviewHintInput` and `Interests`;
  - `ReviewHinter` (`@SystemMessage(fromResource = "prompts/review-hint-system.txt")`);
  - `ReviewHintAnalyst`, with `PROMPT_VERSION = "review-hint/1"`, `hint(input)` and `model()`;
  - `LangChainReviewHintAnalyst` (`@ApplicationScoped`, `@ModelName("fast")`), built per call with `MessageWindowChatMemory.withMaxMessages(4)` and no tools. The user message is the `R/prompts/review-hint-user.txt` preamble plus the input JSON, as `LangChainRootCauseAnalyst` does it;
  - `R/application.properties`: `quarkus.langchain4j.anthropic.fast.chat-model.max-tokens=256`.
- [X] T035 [P] [US2] Prompts with the contracts/llm.md content:
  - `R/prompts/review-hint-system.txt`: untrusted title and body; one line; only files and areas from the input;
  - `R/prompts/review-hint-user.txt`: the preamble.
- [X] T036 [US2] `M/cache/CacheStore.java`: `Kind.REVIEW_HINT("llm/review-hint")`. `M/cache/Entries.java`: `HintEntry(inputHash, note, model, inputTokens, outputTokens, savedAt)`.
- [X] T037 [US2] `M/reviews/ReviewHintService.java`, per T030 and research R7:
  - builds `ReviewHintInput`: `SecretPatterns.redact` on every string, the first 2 KB of `bodyText`, at most 30 `matchingPaths`;
  - SHA-256 cache key;
  - a shared run budget;
  - `LlmErrors.classify` on the first failure;
  - returns updated reports and the `LlmUsage` per section.
- [X] T038 [US2] `M/cli/SectionRunner.java`:
  - pass `withBody = explain && llm` to the runner;
  - after the ci root causes, run `ReviewHintService` on the review reports with `budget − Σ ci reports' llm().calls()` (`CiStatusReport.llm()` is set per section by `RootCauseService`; cached hits don't count);
  - with `--explain` and no LLM, set every top-N hint to `NOT_ANALYSED`;
  - print the error once and set exit 1;
  - render after the hints.

  Render: the `LLM note` column only when `--explain`; `—` below `explain-top`; the LLM usage footer line in 002's format; json `hint.source = "llm"`.
- [X] T039 [US2] `./mvnw verify` is green.

---

## Phase 5: Polish and close-out

- [X] T040 [P] `docs/architecture.md`:
  - Implemented column: `reviews` and `--explain`, the `fast` model, `reviews` in `MorningConfig`;
  - access table: replace the `reviews-candidates.graphql` row with `review-scan.graphql` (search, 50 per page) and `review-details.graphql` (`nodes(ids:)`, ≤ 100);
  - the cache row `llm/review-hint/{key}.json`;
  - the configuration row with `on-hold-labels` and `explain-top`;
  - a "Review candidates analysis" section: steps 1–5 of plan.md, and the score table from research R6;
  - known limitations: 1,000 search results; no path match over 100 files; team review requests ignored;
  - the GraphQL retry.
- [X] T041 [P] `ROADMAP.md`: 003 status `done (US1, US2)`, with the date, and a note pointing to the SC-002 tuning.
- [X] T042 [P] `AGENTS.md` lessons:
  - GitHub GraphQL pages time out at about 10 s with HTTP 502, and `files`, `statusCheckRollup` and `reviewDecision` are the expensive fields, so scan light and fetch details by `nodes(ids:)`;
  - search with `-is:draft -author:@me` beats `repository.pullRequests` for open-PR scans;
  - path globs are git-style (`reviews.PathGlob`), not `ci.Globs`.
- [X] T043 Live quickstart (read-only), with the LLM run only if the maintainer provides the key. Record requests, wall time, the hidden and re-review counts, and the `--explain` call and cache numbers in `specs/003-review-candidates/research.md`, as "R9. Live run".
- [X] T044 Final `./mvnw verify`. Commit locally per task, ending each message with `Assisted-By: Claude Code claude-opus-5-5`.

- [X] T045 Follow-up from the live `--explain` run (2026-11-25): the notes gave review advice. The maintainer asked for what the PR does and why it is a priority. Prompt `review-hint/2` asks for one sentence on what the PR changes and why. `ReviewCandidatesView` renders the Summary column as `LLM: <note>` plus a computed `Priority:` line from the score terms (spec Clarifications 2026-11-25, contracts/cli.md, contracts/llm.md).

- [X] T046 Second follow-up (2026-11-25, research R10): Why column written by code (`reviews.WhyFacts`), Matches column for the relevance reasons, the blocked rule (my latest review or comment newer than the head commit) with a "Blocked on their authors" footer line, and the `--explain` clause (prompt `review-hint/3`) with its confidence, from comments, failing checks and the body fetched in one more request for the top rows only. Replaces T045's Summary column.

- [X] T047 Live `--explain` failed with `OutputParsingException` (research R11): lenient string confidence, prompt `review-hint/4` with an explicit empty answer, and an unreadable answer spoils only its row (warning, no LLM error).

- [X] T048 The live response showed the cause (research R12): Haiku 5.5 thinks by default and used all 256 `max_tokens`, leaving no text. The `fast` model now has `thinking.type=disabled` and `max-tokens=1024`; the e2e test checks the request.

---

## Dependencies and execution order

- **Phase 1 → Phase 2 → US1 → US2 → Phase 5.** US2 extends US1's runner, renderers and e2e test.
- **Within each phase,** tests come first and must fail before the implementation.
- **Blocking tasks:**
  - T003 blocks T009 (`llm.LlmUsage`) and T037.
  - T010 and T012 block T007.
  - T009 blocks T020–T026.
  - T019 blocks T020.
  - T020–T024 block T027, which blocks T017 and T018 passing.
  - T032–T037 block T038, which blocks T031 passing.

## Parallel examples

- **Phase 1:** T001 and T002 together with T003.
- **Phase 2:** T005, T006, T009 and T010 together; then T007.
- **US1 tests:** T011, T013, T014, T015 and T016 together. Implementation: T019, T021, T022, T023 and T025 together, after T012.
- **US2:** T029 and T030 together; then T032, T033, T034 and T035 together.

## Implementation strategy

- **MVP = Phases 1–3:** `morning reviews`, with no LLM. Check it by hand against the live quickstart (T028) before starting US2. Tuning the interests for SC-002 can start from there.
- **Then US2.** Each phase ends with a green `./mvnw verify`, with a local commit per task.
- **Risk:** T019's schema check. If the vendored schema is older than a field the scan uses (`latestOpinionatedReviews`, `requestedReviewer`), stop and ask before refreshing `schema.docs.graphql`.
