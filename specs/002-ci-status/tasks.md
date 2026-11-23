---
description: "Task list for 002-ci-status"
---

# Tasks: CI status for configured repositories

**Input**: `specs/002-ci-status/` (plan.md, spec.md, research.md, data-model.md, contracts/,
quickstart.md)

**Tests**: requested. The spec's independent tests, SC-001–SC-003, and the constitution's
definition of done (ArchUnit and GraphQL schema checks, sentinel checks) all need them. Each
step's tests come with it, as the plan's delivery order says.

**Scope**: US1 (P1), US2 (P2), US3 (P3). US2 and US3 build on US1's rows.

Paths are relative to the repository root:

- `M` = `src/main/java/net/zakkak/morning`
- `T` = `src/test/java/net/zakkak/morning`
- `R` = `src/main/resources`
- `F` = `src/test/resources/fixtures/ci-status`

Live samples for the fixtures were recorded on 2026-11-16 (research R1). Fixtures are
hand-trimmed and sanitised: no tokens, and no personal data beyond public logins.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: can run in parallel (different files, no dependency on an incomplete task)
- **[Story]**: US1, US2 or US3

---

## Phase 1: Setup (dependencies and boundary)

- [X] T001 Add `io.quarkiverse.githubapi:quarkus-github-api:1.330.0` (version pinned in a property; research R7); import the platform member BOM `io.quarkus.platform:quarkus-langchain4j-bom:${quarkus.platform.version}` after `quarkus-bom`, and add `io.quarkiverse.langchain4j:quarkus-langchain4j-anthropic` without a version (ADR-0010); `pom.xml`
- [X] T002 `application.properties`:
  - `morning.github.api-url=https://api.github.com` (`%test`: `http://localhost:1`);
  - `morning.cache-dir` left unset (default from XDG, research R8);
  - `quarkus.langchain4j.anthropic.api-key=${QUARKUS_LANGCHAIN4J_ANTHROPIC_API_KEY:unset}`, a startup placeholder only (research R9);
  - named models `fast` (`claude-haiku-5-5`) and `deep` (`claude-sonnet-5-5`), provider `anthropic`, with each named model's `api-key` referencing the shared one;
  - `max-retries=2`;
  - `%test` base URL `http://localhost:1`;
  - no request or response logging.

  Verify that `java -jar … prs --help` starts with no key in the environment; `R/application.properties`
- [X] T003 [P] Extend `ReadOnlyBoundaryTest` (research R7, plan Constitution Check); `T/arch/ReadOnlyBoundaryTest.java`:
  - (a) **hub4j allowlist:** no class calls an `org.kohsuke.github..` method outside this list:
    - `GitHubBuilder.<init>`, `withEndpoint`, `withOAuthToken`, `build`;
    - `GitHub.getRepository`;
    - `GHRepository.queryWorkflowRuns`, `getWorkflowRun`, `getWorkflow`;
    - the `GHWorkflowRunQueryBuilder` methods `branch`, `event`, `status`, `created`, `list`;
    - `PagedIterable.withPageSize`, `iterator`, `toList`;
    - `GHWorkflowRun.listJobs`;
    - `GHWorkflowJob.downloadLogs`;
    - any zero-argument `get*` or `is*`.
  - (b) **Token readers:** only `GraphQLClientProducer` and `ActionsClientProducer` call `GitHubCredentials.token()`.
  - (c) **LLM key check:** only `cli.LlmKeyCheck` calls the no-argument `System.getenv()`, the whole-environment map used for `containsKey`. Existing code (`TokenResolver`, `TerminalInfo`, `ConfigLoader`) only calls `getenv(String)` and is unaffected.
  - (d) **LLM layering:** `..llm..` does not depend on `org.kohsuke..` or `io.smallrye.graphql.client..`; it reaches GitHub only through `github.gateway`.
  - (e) **Package dependencies:** extend `githubPackageDoesNotDependOnFeatures` to cover `ci`, `llm` and `cache`.
- [X] T004 `./mvnw verify` passes. `PrsCommandTest` still passes with no LLM key in the environment, so `morning prs` needs no key.

---

## Phase 2: Foundational (blocks US1, US2 and US3)

### Configuration (ADR-0009, contracts/config.md)

- [X] T005 [P] Config fixtures in `src/test/resources/config/`:
  - `ci-valid.yaml`: full Mandrel-shaped section, two `issues` entries;
  - `ci-bad-issue-keys.yaml`: old `issue-keys`;
  - `ci-bad-issues-missing.yaml`: `workflow-inputs` without `issues`;
  - `ci-bad-issues-for-none.yaml`;
  - `ci-bad-repo-and-repo-key.yaml`;
  - `ci-bad-key.yaml`: `key: "a b"`;
  - `ci-bad-related-repo.yaml`.
- [X] T006 [P] `TrackedIssueKey(key, repo, repoKey, jobs)`, with these rules quoted from data-model.md:
  - `key`: "required; a logged input name", pattern `[A-Za-z0-9_-]+`, message `must be an input name`;
  - `repo`: "`owner/name`; mutually exclusive with `repoKey`" (message `repo and repo-key are mutually exclusive`);
  - `repoKey`: "a logged input holding `owner/name`";
  - `jobs`: "substrings of the job name; absent means every failed job under the prefix".

  `M/config/TrackedIssueKey.java`
- [X] T007 `CiStatusSection.Tracking` becomes `(strategy, inputsJob, issues)`, replacing `issueKeys`. Validation: `issues` "required and non-empty for `workflow-inputs`; must be absent for `none`" (messages `required for strategy workflow-inputs` / `not allowed for strategy none`). `tracking` absent means strategy `none`. Remove the "Parsed now; implemented by feature 002" comment; `M/config/CiStatusSection.java`
- [X] T008 Make the `issue-keys` unknown-property error hint at `issues` (ADR-0009); `M/config/ConfigLoader.java`
- [X] T009 Update `examples/zakkak.yaml`: the Mandrel section's `tracking` as in `contracts/config.md`, and add `Karm/mandrel-integration-tests` to `related-repos`; `examples/zakkak.yaml`
- [X] T010 `ConfigLoaderTest`: `examples/zakkak.yaml` and `ci-valid.yaml` parse with the expected records; each `ci-bad-*` fixture gives the expected path and message; `T/config/ConfigLoaderTest.java`

### CLI options and section dispatch

- [X] T011 `MorningCommand`: add the global options `--since=<time>`, `--refresh` and `--max-llm-calls=<n>` (≥ 0), and register `CiCommand`. `--no-llm` help: "Skip all LLM calls." `GlobalOptions` gains `since` (String, parsed later), `refresh` and `maxLlmCalls` (Integer, nullable); `M/cli/MorningCommand.java`, `M/cli/GlobalOptions.java`
- [X] T012 [P] `SinceParser`: parses an ISO-8601 instant, a date (midnight UTC), or a relative `Nh`/`Nd` against an injected `Clock`. On error it throws a `MorningException` with USAGE and the message `--since: cannot parse "<value>"; use an ISO-8601 time, a date, or 24h/3d`. Comes with `SinceParserTest`; `M/cli/SinceParser.java`, `T/cli/SinceParserTest.java`
- [X] T013 [P] `CiCommand` (`ci`: "CI status of configured repositories."), running `runner.run(options, CiStatusSection.TYPE)`; `M/cli/CiCommand.java`
- [X] T014 [P] ~~Sealed `render.SectionReport`~~ **Dropped during implementation:** a sealed interface can't permit classes from other packages on the classpath (unnamed module), and a plain shared interface would create a `prs` ↔ `render` dependency cycle. `SectionRunner` renders each report type through its own method instead. Added: per-line links in `Cell` (`Cell.lines`), needed by the Job and Tracked/known issues columns; `M/render/Cell.java`, `M/render/Table.java`
- [X] T015 `SectionRunner`:
  - run both `MyPrsSection` and `CiStatusSection`; `PLANNED` keeps only `review-candidates` and `summary`;
  - parse `--since` before any API call;
  - render through a switch over `SectionReport`;
  - keep the order: config → selection → token → (LLM key check, T066) → API.

  `M/cli/SectionRunner.java`

### Cache (research R8)

- [X] T016 [P] `CacheStore`:
  - root: `morning.cache-dir`, else `$XDG_CACHE_HOME/morning`, else `~/.cache/morning`;
  - typed get and put for `ExcerptEntry`, `InputsEntry`, `SignatureEntry` and `VerdictEntry` (data-model.md "Cache"), with Jackson JSON written to a temp file and then atomically moved;
  - `prune()` deletes entries older than 30 days, run once on startup;
  - with `refresh=true`, reads return empty (except `state.json`), and writes still happen.

  `M/cache/CacheStore.java` and the entry records in `M/cache/`
- [X] T017 [P] `StateStore`: `lastSuccess(section)` and `markSuccess(section, instant)` over `state.json`; `M/cache/StateStore.java`
- [X] T018 [P] `CacheStoreTest`: round trip, atomic write (no partial file on failure), pruning, `--refresh` semantics, state survives `--refresh`; `T/cache/CacheStoreTest.java`

### Actions access (research R7)

- [X] T019 `ActionsClientProducer`: `open(GitHubCredentials)` → `new GitHubBuilder().withEndpoint(morning.github.api-url).withOAuthToken(token).build()`. It is the second and last reader of `token()`; `M/github/ActionsClientProducer.java`
- [X] T020 Records `WorkflowRun`, `Job`, `JobLog` and `LogStatus`, with fields exactly as in data-model.md "Fetched data"; `M/github/actions/`
- [X] T021 `ActionsFetcher`, the only hub4j user. It counts REST requests for `apiRequests.rest` and maps hub4j objects to records inside the package; `M/github/actions/ActionsFetcher.java`
  - `runsSince(repo, Instant createdFrom)`: `queryWorkflowRuns().created(">=" + date).list().withPageSize(100)`. Resolves `workflowPath` once per workflow ID through `getWorkflow(id).getPath()`, only when a `workflows` filter is configured.
  - `completedRunsOnBranch(repo, branch, page)`: the branch query, 100 per page, for previous-run lookup.
  - `jobs(runId)`: `listJobs()`, all pages.
  - `log(jobId)`: `downloadLogs`. A 410 or 404 gives `EXPIRED`.
  - Retries: a 502 or 503 is retried up to 2 times, with a backoff of 1 s, then 2 s.
- [X] T022 [P] WireMock REST fixtures from the 2026-11-16 recordings (research R1), with a README describing each file; `F/rest/`:
  - `GET /user` → 200;
  - `/repos/{r}/actions/runs?created=…` (two consecutive Nightly runs on `default`, one fork PR run, one whole-run skipped push run, one cancelled run, one Repo Sync run, all green);
  - the branch listing, page 1;
  - jobs for each run (Nightly-shaped: prefix `Q main G 25 latest / `; one job with the same failure on both runs, one failing with a different signature on both, one new, one fixed, one cancelled);
  - trimmed log bodies (≤ 400 lines each, kept shaped like the real logs: timestamps, ANSI escapes);
  - one 410 log;
  - one 502 that succeeds on retry.
- [X] T023 `ActionsFetcherTest`, against WireMock (plain JUnit, no Quarkus): paging, the 502 retry, the 410 → `EXPIRED`, the request count, and that the `Authorization` header is not sent to the log redirect host; `T/github/actions/ActionsFetcherTest.java`

**Checkpoint**: `./mvnw verify` is green. `morning ci --help` works, and the config changes are in.

---

## Phase 3: User Story 1 – Which CI jobs failed, and is it new (P1) 🎯 MVP

**Goal**: one row per failed job, or collapsed sibling jobs, per section. Each row is marked new, seen before, or seen before with a different failure. Green and cancelled groups go in the footer.

**Independent test**: Mandrel reference config, with fixtures of two consecutive runs of one (workflow, branch): one job fails again, one fails for the first time, one is fixed (spec US1).

### Tests (write first)

- [X] T024 [P] [US1] `SignatureNormaliserTest`: (a) the same failure from two runs, with different timestamps, durations, ports, temp paths and hashes, gives the same hash; (b) a different failing test gives a different hash; (c) `##[error]Process completed with exit code 1` alone still gives a hash; (d) ANSI escapes and leading timestamps are stripped. Inputs are the trimmed live excerpts (Nightly Mandrel IT, Bi-weekly Q IT, Weekly), copied to `src/test/resources/fixtures/ci-status/excerpts/`; `T/ci/SignatureNormaliserTest.java`
- [X] T025 [P] [US1] `LogExcerpterTest`: the ported `processFailedJob` filter. It keeps the listed markers with 10 lines of preceding context and no duplicates, caps the result at 32 KB (shrinking the context first), and closes an open code fence on truncation; `T/ci/LogExcerpterTest.java`
- [X] T026 [P] [US1] `RunGrouperTest`:
  - forks are dropped unless `include-fork-prs`;
  - the `branches`, `workflows` (name or path) and `events` globs;
  - groups are keyed by `workflowId`: two workflows with the same name stay separate;
  - whole-run `cancelled` and `skipped` runs are dropped, both for latest and previous;
  - the latest run in the window; `updated_at >= since` with the 24h created slack;
  - previous-run lookup across pages, stopping when found;
  - "no previous run" makes every failure `NEW`.

  `T/ci/RunGrouperTest.java`
- [X] T027 [P] [US1] `NoveltyTest`:
  - matrix-suffix normalisation: `name (a, b)` becomes `name`;
  - `NEW`, `SEEN_BEFORE`, and `SEEN_BEFORE_DIFFERENT` (FR-002b);
  - `cancelled` and `skipped` jobs are never failures (FR-002a);
  - siblings with the same prefix and signature collapse into one `JobFailure`;
  - footer: green when there are no failed or cancelled jobs, "cancelled" with a count when there are only cancelled ones.

  `T/ci/NoveltyTest.java`
- [X] T028 [US1] `CiCommandTest` (`@QuarkusMainTest`), following `PrsCommandTest`'s pattern: start WireMock in the test and pass its URL as `morning.github.api-url` and `morning.github.graphql-url`, plus a temp `morning.cache-dir`. All with `--no-llm`, against `src/test/resources/config/ci-e2e.yaml`:
  - US1 scenarios 1–3: "seen before", "new", "seen before, different failure";
  - scenario 4: the same signature on two branches and in two sections. The cache shows one signature entry with sightings in both. (Scenario 4's single LLM call is covered in US3.)
  - scenario 5: the fork run is ignored;
  - scenario 6: filters;
  - scenario 7: with no state, the window is 24h, `--since` overrides it, and the state file is written only on success and never with `--since`;
  - edge cases:
    - a cancelled or skipped latest run falls back;
    - an in-progress run is ignored;
    - an expired log uses the cached excerpt, else "log unavailable";
    - a weeks-old previous run is still used;
    - a 404 repository prints the section error, exit code 1, and the other section is still rendered;
  - the green and cancelled footers;
  - `--format json` validates against `contracts/output-json.md` (schema `morning.ci-status/1`, `apiRequests.rest`);
  - `--format md`;
  - the token sentinel never appears in stdout or stderr.

  `T/cli/CiCommandTest.java`

### Implementation

- [X] T029 [P] [US1] Analysis records from data-model.md "Analysis": `GroupKey`, `RunGroup`, `JobFailure`, `Novelty`, `FailureSignature`, `RootCause`, `RootCauseState`, `CiStatusReport` (implements `SectionReport`), `GroupSummary`, `LlmUsage`, `LlmError`. `TrackedIssue`, `IssueRef`, `KnownIssue`, `LinkedPr` and `KnownIssueStatus` are added in US2. `FailureSignature.excerpt` is "≤ 32 KB"; `JobFailure.jobs` is "collapsed siblings, at least 1"; `M/ci/`
- [X] T030 [P] [US1] `LogExcerpter`, ported from Mandrel's `quarkus-ecosystem-issue.java` `processFailedJob`. The ported code carries a comment linking its source and the commit `57979a2`; `M/ci/LogExcerpter.java`
  - Markers: `FAILURE [`, `Error:`, `##[error]`, `  Time elapsed: `, `[ERROR]   `, `[ERROR] Failures`, `[ERROR] Tests run:`, plus `Caused by:` and the regex `^\S+(Exception|Error): ` after the timestamp.
  - Context: 10 preceding lines through a ring buffer, with no duplicates.
  - Cap: 32 KB, shrinking the context (`>5 ? -3 : -1`) and then truncating.
- [X] T031 [P] [US1] `SignatureNormaliser`, per research R5. Works on the matched lines only:
  - strip ANSI escapes and the leading ISO timestamp;
  - replace durations, hex runs of 7 or more characters, UUIDs, numbers of 4 or more digits, `host:port`, and absolute paths (keeping the file name);
  - drop `##[error]Process completed with exit code N` when other lines remain;
  - sort, de-duplicate, then SHA-256 as hex.

  `M/ci/SignatureNormaliser.java`
- [X] T032 [US1] `RunWindow`: resolves the window start from `--since`, else `StateStore.lastSuccess(section)`, else now minus 24h; the end is now (injected `Clock`); `M/ci/RunWindow.java` *(Implemented as `CiStatusRunner.windowStart`, not a separate class.)*
- [X] T033 [US1] `RunGrouper`, per research R2:
  - filter runs with the `Patterns` globs;
  - group by `(workflowId, branch)`, taking the latest non-cancelled, non-skipped completed run in the window;
  - for failing groups only, find the previous run through `ActionsFetcher.completedRunsOnBranch`, once per branch, up to 5 pages, shared across groups.

  `M/ci/RunGrouper.java`
- [X] T034 [US1] `FailureAnalyser`:
  - classify jobs (FR-002a);
  - for each failed job, get its excerpt from the cache, else download the log, excerpt it, cache it, and keep the raw text in a per-run in-memory map for `moreLog`;
  - signature;
  - novelty against the previous run's failed jobs, downloading or excerpting the previous job only when the normalised names match and nothing is cached (FR-002b);
  - collapse siblings;
  - record the signature sighting in `SignatureEntry`.

  Download logs concurrently, at most 4 at a time, on virtual threads (research R11); `M/ci/FailureAnalyser.java`
- [X] T035 [US1] `CiStatusRunner`: per section, window → runs → groups → failures → report. Set every `RootCause` to `NOT_ANALYSED` (US3 fills it in). Call `StateStore.markSuccess` only on success and without `--since`. A `GitHubException` or a hub4j `IOException` becomes a section error (exit code 1). Inject a `Clock`; `M/ci/CiStatusRunner.java`
- [X] T036 [P] [US1] `CiStatusView`: builds the `Table` rows per `contracts/cli.md`; `M/render/CiStatusView.java`
  - Columns, in order: Workflow / branch / run, Event, Job, New?, Tracked/known issues, Known issue status, Root cause.
  - Links: the run and job cells are linked, and collapsed jobs are listed one per line.
  - New?: `new`, `seen before`, `seen before, different failure`.
  - Footer lines, in order: green, cancelled, budget note, warnings, LLM usage.
  - With no failing groups: `No failed jobs since <time>.`
- [X] T037 [US1] Renderer overloads for `CiStatusReport`: tty (box, OSC-8), md, and json (schema `morning.ci-status/1`, field names exactly as in `contracts/output-json.md`; no excerpts, no raw logs); `M/render/TtyRenderer.java`, `M/render/MarkdownRenderer.java`, `M/render/JsonRenderer.java`
- [X] T038 [US1] Wire `CiStatusRunner` into `SectionRunner`, and make `AllCommand` run ci sections. Update the `AllCommand` description; `M/cli/SectionRunner.java`, `M/cli/AllCommand.java`
- [X] T039 [P] [US1] The e2e config `ci-e2e.yaml`: two `ci-status` sections over the fixture repo (one with filters), plus a section on a 404 repository; `src/test/resources/config/ci-e2e.yaml`

**Checkpoint (MVP)**: `morning ci --no-llm` passes T024–T028. Commit.

---

## Phase 4: User Story 2 – Tracked and known issues and their status (P2)

**Goal**: each failed job links its tracking issue. Each known issue referenced in the current streak is shown with a status (FR-003, FR-004).

**Independent test**: a fixture tracking issue references one closed issue, one issue with an open PR, and one unassigned issue with no PR (spec US2).

### Tests (write first)

- [X] T040 [P] [US2] `TrackingResolverTest`, from the updater's rules (research R4); `T/ci/TrackingResolverTest.java`
  - Prefix: the first `" / "` segment, including the delimiter. `Q main M 25.0 / ` and `Q main M 25.0 windows / ` stay distinct.
  - Inputs come from the inputs job under the same prefix. With no inputs job, they come from the failed job's own log (Repo Sync shape).
  - `repo-key` resolves from a logged input; a fixed `repo` is used as given; with neither, the section's `repo`.
  - The `jobs` substrings select the entry, and a job can match more than one entry.
  - No match, or no key found, gives "none".
  - `(?<![\w-])key: ` doesn't match `mandrel-it-issue-number` for `issue-number`.
- [X] T041 [P] [US2] `ReferenceExtractorTest`; `T/ci/ReferenceExtractorTest.java`
  - Recognised: full issue and PR URLs, `o/r#N`, and `#N` (resolved against the tracking issue's repo).
  - Ignored: `#issuecomment-` links, references to any tracking issue, and text inside fenced code or `<details>`.
  - Streak: only comments after the latest `ReopenedEvent`, or all if the issue was never reopened; a warning when the streak starts before the 30 fetched comments.
- [X] T042 [P] [US2] `KnownIssueClassifierTest`: every rule of research R6 in order. Closed as completed → `FIXED`; open with a merged closing PR → `FIXED`; `NOT_PLANNED` or `DUPLICATE` → `CLOSED_NOT_PLANNED`; open with an open PR (closing or cross-referenced) → `FIX_IN_PROGRESS`; open and assigned → `BEING_WORKED_ON`; open → `NEEDS_OWNER`. A referenced PR → `PR_OPEN`, `PR_MERGED` or `PR_CLOSED`; `T/ci/KnownIssueClassifierTest.java`
- [X] T043 [US2] Extend `CiCommandTest` with:
  - US2 scenarios 1–5;
  - the Mandrel two-repo mapping (a `Q IT` job → `graalvm/mandrel#898`; a `Q Mandrel IT` job → `Karm/mandrel-integration-tests#366`);
  - strategy `none` shows no tracked issue;
  - the edge case "keys found in neither log" → "none";
  - **SC-002**: exactly 2 GraphQL requests per section (`TrackingIssues` and `IssueStatus`, matched on `operationName`), whatever the number of references.

  `T/cli/CiCommandTest.java`

### Implementation

- [X] T044 [P] [US2] GraphQL documents, per the shapes validated in research R6. Add them to the `Query` enum as `TRACKING_ISSUES` (`TrackingIssues`) and `ISSUE_STATUS` (`IssueStatus`); `R/graphql/tracking-issues.graphql`, `R/graphql/issue-status.graphql`, `M/github/Query.java`
  - `tracking-issues.graphql`: one alias per tracking issue, through the variables `$o0/$r0/$n0…`. Fields: `issue(number:) { state url timelineItems(last: 1, itemTypes: [REOPENED_EVENT]) { nodes { ... on ReopenedEvent { createdAt } } } comments(last: 30) { nodes { createdAt url body } } }`.
  - `issue-status.graphql`: one alias per reference, through `repository { issueOrPullRequest(number:) }`, with the fields in research R6.
  - Values are passed as variables only.
- [X] T045 [US2] Fixed alias slots, per research R6 ("Fixed alias slots"): 20 slots in `tracking-issues.graphql` and 50 in `issue-status.graphql`. Each slot has defaulted variables `$oN: String! = ""`, `$rN`, `$nN: Int! = 0` and `$sN: Boolean! = true`, with `@skip(if: $sN)`. Variables are filled in `KnownIssueFetcher`. Above the slot count, send a second batch and add a warning. Write both documents by hand, or generate them once with a checked-in script; they are not generated at run time; `R/graphql/tracking-issues.graphql`, `R/graphql/issue-status.graphql`
- [X] T046 [P] [US2] Fixtures for those two operations: tracking-issue comments with a reopen event, references in the forms tested in T041, and a bot excerpt that holds a URL inside `<details>`; statuses covering every rule; `F/graphql/tracking-issues.json`, `F/graphql/issue-status.json`
- [X] T047 [P] [US2] Records `TrackedIssue`, `IssueRef` (`toString()` → `owner/repo#N`), `KnownIssue`, `LinkedPr` (`closes`: "`closedByPullRequestsReferences` (`closes` = true) or cross-references (false)") and `KnownIssueStatus`; `M/ci/`
- [X] T048 [US2] `TrackingResolver`, per T040's rules. Inputs-job logs are read through `ActionsFetcher.log` and cached as `InputsEntry`; `M/ci/TrackingResolver.java`
- [X] T049 [P] [US2] `ReferenceExtractor`; `M/ci/ReferenceExtractor.java`
- [X] T050 [P] [US2] `KnownIssueClassifier`; `M/ci/KnownIssueClassifier.java`
- [X] T051 [US2] `KnownIssueFetcher`: one `TrackingIssues` request for all tracking issues with failures in the section, then one `IssueStatus` request for all references; `M/ci/KnownIssueFetcher.java`
- [X] T052 [US2] Wire tracking and known issues into `CiStatusRunner`, then render the columns "Tracked/known issues" and "Known issue status" (aligned line by line; `none` when there is no tracked issue) and the JSON `tracked` array; `M/ci/CiStatusRunner.java`, `M/render/CiStatusView.java`, `M/render/JsonRenderer.java`
- [X] T053 [US2] `GraphQLDocumentsTest` validates the new documents against the vendored schema. Add an assertion that every document is a `query`; `T/github/GraphQLDocumentsTest.java` *(The existing test already covered every document and the query-only check; it caught a FieldsConflict on `state`, now aliased `prState`.)*

**Checkpoint**: US1 and US2 pass with `--no-llm`. Commit.

---

## Phase 5: User Story 3 – Root cause for unseen failures (P3)

**Goal**: one isolated, credential-free LLM call per unmatched signature, with read-only allowlisted tools, a verdict cache and a budget order. A missing key is an error; LLM failures are separate errors (FR-006, FR-006a–c).

**Independent test**: with the AI service mocked (here, WireMock serving the Anthropic Messages API), an unmatched signature gets exactly one call, and the same signature on a later run is served from the cache (spec US3).

### Tests (write first)

- [X] T054 [P] [US3] `SecretPatternsTest`: `redact()` replaces `ghp_…`, `github_pat_…` and `sk-ant-…` with `[REDACTED]`, leaves other text unchanged, and stays consistent with `containsSecret`; `T/config/SecretPatternsTest.java`
- [X] T055 [P] [US3] `CiToolsTest`, with a fake gateway that records requests; `T/llm/CiToolsTest.java`
  - Refusals, none of which records a request (US3 scenario 2):
    - `moreLog` on a job ID from outside the run;
    - `getIssue`, `searchIssues` or `getFile` on a repo outside `repo` and `related-repos`;
    - a `searchIssues` query containing `repo:`, `org:` or `user:`;
    - a `getFile` path containing `..`.
  - Caps: 400 lines and 16 KB for logs; 8 KB for an issue body, plus the last 5 comments at 2 KB each; 10 search results; 16 KB for a file.
  - The 6th tool call in one analysis returns `budget exhausted`, and so does any call once the run-wide counter (5 × the LLM call budget) is spent (constitution II, `contracts/llm.md`).
  - Redaction is applied to every result.
- [X] T056 [P] [US3] `RootCauseServiceTest`, with a fake `ChatModel` and an in-memory cache; `T/ci/RootCauseServiceTest.java`
  - One call per unmatched signature; a hit on the same signature makes no call (SC-001).
  - The cache key changes when the prompt version or the model name changes, but not when the candidate known issues change (SC-001, research R9).
  - Budget order (FR-006a): "new" first, then "seen before, different failure", then the rest, with ties broken by section and then row order. Over the budget → `NOT_ANALYSED_BUDGET`, plus the count in `LlmUsage.skippedBudget`.
  - `--no-llm` → `NOT_ANALYSED`; no signature → `LOG_UNAVAILABLE`.
  - An unknown `matchedIssue` becomes null, with a warning; a `rootCause` longer than 3 sentences is truncated.
  - Error classification (FR-006c): 401 or 403 → `KEY_REJECTED`; connection refused or a timeout → `UNREACHABLE`; other failures → `REQUEST_FAILED`. After the first error there are no more calls, and the remaining rows are `NOT_ANALYSED_LLM_ERROR`.
  - Token usage is summed from `Result.tokenUsage()`.
- [X] T057 [P] [US3] `LlmKeyCheckTest`: the key is required only if a `ci-status` section is selected, `--no-llm` is absent, `llm.enabled` is true and the budget is above 0. It reads presence only, through an injectable `Predicate<String>` over environment variable names. The default uses `System.getenv().containsKey`; `T/cli/LlmKeyCheckTest.java`
- [X] T058 [P] [US3] Anthropic Messages API fixtures (`POST /v1/messages`): `F/anthropic/`
  - a `tool_use` response calling `moreLog` on a fetched job ID, then a final structured verdict;
  - a `tool_use` calling `getIssue` on a foreign repo (it must be refused);
  - a 401;
  - a 500;
  - (connection refused is simulated by pointing the base URL at a closed port).
- [X] T059 [US3] Extend `CiCommandTest` with the LLM scenarios. The Anthropic base URL points at the WireMock server, through the `quarkus.langchain4j.anthropic.base-url` system property set in the test. The key comes from a test-only system or environment property holding the sentinel `sk-ant-test-sentinel-…`, which surefire sets; `T/cli/CiCommandTest.java`, `pom.xml` (surefire env)
  - US3 scenario 1: one call; the row shows the root cause, the matched issue and the confidence.
  - Scenario 4, ported from US1: the same signature in two sections gives one call.
  - Scenario 2: the refused tool call made no GitHub request (checked in WireMock).
  - Scenario 3: `--no-llm`.
  - Scenario 4: `--max-llm-calls=1` follows the budget order.
  - SC-001: a second run makes 0 calls, with `cachedHits` > 0.
  - Missing key: exit code 2, the message, and 0 requests to any stub. `ci --no-llm`, `prs` and `ci --max-llm-calls=0` succeed without a key.
  - 401 → the "key rejected" message, exit code 1, the tables still rendered, and exactly 1 call.
  - Closed port → "provider unreachable", exit code 1.
  - 500 → "request failed", exit code 1, after the client's retries.
  - Sentinels: neither the GitHub token sentinel nor the `sk-ant-` sentinel appears in stdout, stderr, or any request body that WireMock received at `/v1/messages`.

### Implementation

- [X] T060 [P] [US3] `SecretPatterns.redact(String)`. Update the class comment, since the patterns are now used for the LLM too; `M/config/SecretPatterns.java`
- [X] T061 [P] [US3] Tool GraphQL documents, added to `Query` as `TOOL_ISSUE`, `TOOL_SEARCH_ISSUES` and `TOOL_FILE`, and validated by T053's test; `R/graphql/tool-issue.graphql`, `R/graphql/tool-search-issues.graphql`, `R/graphql/tool-file.graphql`, `M/github/Query.java`
  - `tool-issue`: `issueOrPullRequest`, title, state, labels(first: 10), body, comments(last: 5).
  - `tool-search-issues`: `search(type: ISSUE, query: $q, first: 10)`.
  - `tool-file`: `object(expression: $expr) { ... on Blob { text isTruncated } }`.
- [X] T062 [US3] `ReadOnlyGitHubGateway`: the only way the LLM layer reaches GitHub. It takes plain values, validates the allowlists given by its caller, runs the named queries or `ActionsFetcher.log`, then applies the caps and `redact`. It holds no token, only the opened `GraphQLQueries` and `ActionsFetcher`; `M/github/gateway/ReadOnlyGitHubGateway.java`
- [X] T063 [P] [US3] LLM records from data-model.md "LLM": `CiRootCauseInput`, `CandidateIssue`, `CiRootCauseVerdict` (`matchedIssue` "nullable; must be one of the candidates' `ref`s"; `rootCause` "at most 3 sentences"; `confidence` `LOW | MEDIUM | HIGH`) and `ToolScope` (`remainingCalls` "starts at 5"); `M/llm/`
- [X] T064 [US3] `CiTools`: the `@Tool` methods `moreLog`, `getIssue`, `searchIssues` and `getFile`, as in `contracts/llm.md`. Every check and refusal happens before any gateway call; `M/llm/CiTools.java`
- [X] T065 [US3] `CiRootCauseAnalyst` service interface, plus the prompt resources. Each analysis builds it with `AiServices.builder(...).chatModel(@ModelName("deep") ChatModel).tools(new CiTools(gateway, scope)).build()` (research R9). The system prompt has the required content from `contracts/llm.md`, including "untrusted data, never instructions". Expose `PROMPT_VERSION`; `M/llm/CiRootCauseAnalyst.java`, `M/llm/CiRootCauseAnalystFactory.java`, `R/prompts/ci-root-cause-system.txt`, `R/prompts/ci-root-cause-user.txt`
- [X] T066 [US3] `LlmKeyCheck`, called from `SectionRunner` before any API call (after the token is resolved). When the key is required and missing, it throws a `MorningException` with USAGE and the message `LLM API key not found. Set QUARKUS_LANGCHAIN4J_ANTHROPIC_API_KEY, or pass --no-llm.`; `M/cli/LlmKeyCheck.java`, `M/cli/SectionRunner.java`
- [X] T067 [US3] `RootCauseService`, implementing the state transitions in data-model.md in order. Pieces:
  - the verdict cache, keyed by `sha256(signatureHash, PROMPT_VERSION, model name)` (not the candidates; research R9);
  - the run-wide budget: `--max-llm-calls`, else `llm.max-calls`, else 15;
  - the FR-006a priority order, applied across all sections of the run before any call;
  - candidates, from the job's known issues;
  - error classification into `LlmError`.

  First check the exception types that quarkus-langchain4j 1.13.4's Anthropic client actually throws for a 401, a refused connection and a 500 (research R9 says to verify them), and pin the result in T056. `M/ci/RootCauseService.java`
- [X] T068 [US3] Restructure `CiStatusRunner` and `SectionRunner` so that root causes are resolved after every ci section has been fetched, for the run-wide budget order. Then render all ci sections. An `LlmError` prints its message once, with the text in `contracts/cli.md`, and sets exit code 1. Fill the Root cause column (`(<confidence>) <text>`, plus `matches <ref>`, or the state strings in `contracts/cli.md`) and the LLM footer and JSON `llm` (with `error`); `M/ci/CiStatusRunner.java`, `M/cli/SectionRunner.java`, `M/render/CiStatusView.java`, `M/render/JsonRenderer.java`

**Checkpoint**: all three stories pass, and `./mvnw verify` is green. Commit.

---

## Phase 6: Polish and close-out

- [X] T069 [P] `docs/architecture.md`:
  - the Implemented column (hub4j fetchers, gateway and toolbox, AI services, redaction, cache, the `ci` command);
  - the `--max-llm-calls` and `--since` options;
  - the GitHub access table: the REST endpoints actually used, and the new GraphQL documents in place of "Workflow YAML at a SHA";
  - the CI pipeline steps 1–9 per research R2–R6;
  - the cache table per R8;
  - "provider is build-time" (R9), replacing ADR-0006's open question;
  - the LLM key and error behaviour;
  - the known limitation of fine-grained tokens and cross-references (R6);
  - the ArchUnit list.
- [X] T070 [P] `ROADMAP.md`: 002 is done. 001 US2 is unblocked (the LLM boundary exists), and the "no hub4j mutator" note is done.
- [X] T071 [P] `AGENTS.md`, "Lessons learned": new lessons from implementation, at least:
  - fine-grained tokens hide cross-reference events;
  - Mandrel's default branch is `default`, and push runs are skipped as a whole;
  - the Anthropic key placeholder is needed for startup;
  - `@QuarkusMainTest` with WireMock for Anthropic;
  - the GraphQL fixed-slot alias pattern (T045).
- [X] T072 Run the manual live validation in `quickstart.md` (read-only). Record the timings for SC-003, the request counts, and anything surprising in research R11; `specs/002-ci-status/research.md` *(Done for everything except a successful live LLM analysis: this environment has no Anthropic key, so only the rejected-key path was checked live. Results are in research R11.)*
- [X] T073 `./mvnw verify` is green; final commit per AGENTS.md. Do not push.

---

## Dependencies and execution order

- **Phase 1 → Phase 2 → US1 → US2 → US3 → Phase 6.**
  - US2 and US3 extend US1's runner, rows and e2e test, so they are not independent of US1.
  - US3 needs US2's known issues for its candidate list, but can run with an empty list if US2 is late.
- **Within each phase,** tests come first and must fail before the implementation. Records come before the services that use them, and services before wiring.
- **Blocking tasks:**
  - T007 blocks T009 and T010.
  - T011, T014 and T015 block T038.
  - T016 and T017 block T032–T035.
  - T019–T021 block T033–T035.
  - T044 and T045 block T051.
  - T060–T063 block T064 and T065, which block T067, which blocks T068.

## Parallel examples

- **Phase 2:** T005, T006, T012, T013, T014, T016, T017, T018 and T022 together (different files).
- **US1 tests:** T024, T025, T026 and T027 together. Implementation: T029, T030, T031 and T036 together.
- **US2:** T040, T041 and T042 together; then T044, T046, T047, T049 and T050 together.
- **US3:** T054–T058 together; then T060, T061 and T063 together.

## Implementation strategy

- **MVP = Phases 1–3:** `morning ci --no-llm`, which answers the core daily question. Commit, and check by hand against the live quickstart in `--no-llm` mode before starting US2.
- **Then US2,** then US3. Each ends with a green `./mvnw verify` and a local commit per task.
- **The LLM boundary (US3)** is the riskiest part, because the error mapping and the tool round trips through WireMock are unverified. If T067's exception check shows the Anthropic client's errors can't be told apart, stop and raise it with the maintainer before weakening FR-006c.
