---
description: "Task list for 001-my-prs"
---

# Tasks: My open PRs status (plus the project skeleton and configuration)

**Input**: `specs/001-my-prs/` (plan.md, spec.md, research.md, data-model.md, contracts/, quickstart.md)

**Tests**: requested. The spec's independent tests, SC-001/SC-003 and the constitution's
definition of done (ArchUnit, GraphQL schema checks) all need them.

**Scope**: US1 (P1) and US3 (P1). US2 (P3) is deferred to after feature 002 (research R1).
US3 comes first because US1 depends on the config loader.

**US2 (P3)** was planned on 2026-11-26 (plan.md, "User Story 2"; research R12–R19) and is
Phase 7 below, T045 onwards. Phases 1–6 are done and unchanged.

Paths are relative to the repository root. `M` = `src/main/java/net/zakkak/morning`,
`T` = `src/test/java/net/zakkak/morning`.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: can run in parallel (different files, no dependency on an incomplete task)
- **[Story]**: US1, US2 or US3

---

## Phase 1: Setup

- [X] T001 Generate the Quarkus 3.40.1 project in place (`groupId` `net.zakkak`, `artifactId` `morning`, extension `picocli`, Java 25) and remove generated sample code; `pom.xml`
- [X] T002 Add extensions `quarkus-smallrye-graphql-client`, `quarkus-jackson`, `jackson-dataformat-yaml`, `quarkus-hibernate-validator`, and test dependencies `quarkus-junit5`, `org.wiremock:wiremock-standalone:3.13.2` (was `quarkus-wiremock-test`; see research R8, as built), `com.tngtech.archunit:archunit-junit5:1.5.1`, `com.graphql-java:graphql-java` (BOM, test scope); `pom.xml`
- [X] T003 Generate the Maven wrapper (`mvn wrapper:wrapper`); `mvnw`, `.mvn/wrapper/`
- [X] T004 [P] `application.properties`: `morning.github.graphql-url=https://api.github.com/graphql`, quiet console logging for the CLI (banner off, level WARN), no header logging; `src/main/resources/application.properties`
- [X] T005 [P] `ReadOnlyBoundaryTest` (ArchUnit): `DynamicGraphQLClient` used only by `github.GraphQLQueries` and `github.GraphQLClientProducer`; `org.kohsuke.github` only in `..github.actions..` (allow empty); `T/arch/ReadOnlyBoundaryTest.java`
- [X] T006 `./mvnw verify` passes on the empty skeleton

---

## Phase 2: Foundational (blocks US1 and US3)

- [X] T007 [P] `ExitCodes` (0 OK, 1 section failed, 2 usage/config/credentials); `M/cli/ExitCodes.java`
- [X] T008 `MorningCommand` top command with global options `--config`, `--section` (repeatable), `--format=tty|md|json`, `--width`, `--no-llm`, `-h`, `-V`; no subcommand runs `all`; `M/cli/MorningCommand.java`

**Checkpoint**: `morning --help` prints the options.

---

## Phase 3: User Story 3 – Configure the routine (P1)

**Goal**: load and validate `config.yaml` into typed sections before any API call.

**Independent test**: `examples/zakkak.yaml` loads; unknown type, missing field, unknown
key, org overlap and secret-looking value each give a `ConfigError` with its path.

### Tests (write first)

- [X] T009 [P] [US3] Config fixtures: valid minimal, unknown type, unknown key, missing `repo` in `ci-status`, include/exclude overlap, bad org name, secret value (`ghp_` + 36 chars), duplicate section names, empty `sections`; `src/test/resources/config/*.yaml`
- [X] T010 [P] [US3] `ConfigLoaderTest`: `examples/zakkak.yaml` parses; each invalid fixture gives the expected path (e.g. `morning.sections[1].include-orgs`); secret value never appears in the message; missing file gives "no configuration found"; `T/config/ConfigLoaderTest.java`

### Implementation

- [X] T011 [P] [US3] `Section` sealed interface with Jackson `@JsonTypeInfo(use = NAME, property = "type")` / `@JsonSubTypes` (`my-prs`, `ci-status`, `review-candidates`, `summary`); `M/config/Section.java`
- [X] T012 [P] [US3] `MyPrsSection(name, includeOrgs, excludeOrgs)`: default name "my-prs"; each org matches `^[A-Za-z0-9-]{1,39}$`; "include-orgs and exclude-orgs must not overlap"; `M/config/MyPrsSection.java`
- [X] T013 [P] [US3] `CiStatusSection` (`repo` required, `branches`, `workflows`, `events`, `include-fork-prs`, `tracking{strategy, issue-keys}`, `related-repos`) and `ReviewCandidatesSection` (`repo` required, `labels`, `paths`, `title-keywords`, `weights`, `on-hold-labels`, `related-repos`), structure only; default name type + repo; `M/config/CiStatusSection.java`, `M/config/ReviewCandidatesSection.java`
- [X] T014 [P] [US3] `SummarySection(name, order)` and `LlmSettings(enabled = true, maxCalls = 15)`; `M/config/SummarySection.java`, `M/config/LlmSettings.java`
- [X] T015 [US3] `MorningConfig(sections, llm)`: at least 1 section, names unique; `M/config/MorningConfig.java`
- [X] T016 [P] [US3] `SecretPatterns` (`gh[pousr]_[A-Za-z0-9]{36,}`, `github_pat_[A-Za-z0-9_]{20,}`, `sk-ant-[A-Za-z0-9_-]{20,}`); `M/config/SecretPatterns.java`
- [X] T017 [US3] `ConfigLoader`: resolve path (`--config`, else `$XDG_CONFIG_HOME/morning/config.yaml`, else `~/.config/morning/config.yaml`); Jackson `YAMLMapper` with `FAIL_ON_UNKNOWN_PROPERTIES`, kebab-case names; Bean Validation; secret scan over the YAML tree; map every failure to `ConfigError(path, message)`; `M/config/ConfigLoader.java`, `M/config/ConfigError.java`

**Checkpoint**: `ConfigLoaderTest` green.

---

## Phase 4: User Story 1 – My PRs in priority order (P1) 🎯 MVP

**Goal**: `morning prs` prints one sorted table of my open PRs, with at most 3 GraphQL
requests and no LLM.

**Independent test**: WireMock fixtures with a changes-requested PR, a failing PR
(fails on base / passes on base / flaky), a green PR and a draft; assert rows, order,
classifications, `apiRequests <= 3`, token never printed.

### GitHub access

- [X] T018 [P] [US1] `GitHubCredentials(token)` with `toString()` = `GitHubCredentials[***]`; `TokenResolver`: `GITHUB_TOKEN`, then `GH_TOKEN`, then `gh auth token` (ProcessBuilder, 10 s timeout, stdout trimmed); failure → credential error, exit 2; `M/github/GitHubCredentials.java`, `M/github/TokenResolver.java`
- [X] T019 [P] [US1] `TokenResolverTest` (env precedence, `gh` missing → error, toString masked); `T/github/TokenResolverTest.java`
- [X] T020 [P] [US1] GraphQL documents: `my-prs.graphql` (R3), `pr-checks-page.graphql`, `base-and-attempts.graphql` (R4+R5; static, node IDs as variables); `src/main/resources/graphql/`
- [X] T021 [P] [US1] Vendor GitHub's public schema and record its date; `src/test/resources/github/schema.docs.graphql`, `src/test/resources/github/SCHEMA_VERSION`
- [X] T022 [US1] `GraphQLDocumentsTest`: every document parses, contains only `query` operations, and validates against the vendored schema; `T/github/GraphQLDocumentsTest.java`
- [X] T023 [US1] `Query` enum of documents and `GraphQLQueries`: load by enum only, reject `mutation`/`subscription` (comment-stripped), count requests, map GraphQL errors to a section failure; `GraphQLClientProducer` builds `DynamicGraphQLClient` with `Authorization: Bearer` from `GitHubCredentials`; `M/github/Query.java`, `M/github/GraphQLQueries.java`, `M/github/GraphQLClientProducer.java`
- [X] T024 [P] [US1] `GraphQLQueriesTest`: mutation and subscription documents are rejected; `T/github/GraphQLQueriesTest.java`

### Analysis

- [X] T025 [P] [US1] Records: `PullRequestNode`, `CheckContext` (outcome mapping: CheckRun FAILURE, TIMED_OUT, CANCELLED, STARTUP_FAILURE, ACTION_REQUIRED → FAILURE; StatusContext FAILURE, ERROR → FAILURE; no conclusion and status != COMPLETED → PENDING), `BaseHistory`, `BaseCommit`, `CheckAttempts`, `Mergeable`, `ReviewDecision`; `M/prs/*.java`
- [X] T026 [P] [US1] `FailureClass`, `CheckFailure`, `PrGroup`, `Action`, `PullRequestStatus`, `MyPrsReport`; `M/prs/*.java`
- [X] T027 [P] [US1] `FailureClassifierTest`: fails on most recent base commit with the same name → UNRELATED_FAILS_ON_BASE; passed there → NOT_ANALYSED; no base counterpart → NOT_ANALYSED; earlier attempt passed → LIKELY_FLAKY; base rule wins over flaky; `T/prs/FailureClassifierTest.java`
- [X] T028 [P] [US1] `PrSorterTest`: groups CHANGES_REQUESTED, CI_FAILURE (LIKELY_FLAKY counts), OTHER; oldest `updatedAt` first; action derivation; `T/prs/PrSorterTest.java`
- [X] T029 [US1] `FailureClassifier` and `PrSorter` (groups, actions, sort); `M/prs/FailureClassifier.java`, `M/prs/PrSorter.java`
- [X] T030 [US1] `MyPrsFetcher`: search with `org:`/`-org:` qualifiers, then paging only when `hasNextPage`, then `base-and-attempts` only when a check fails; returns `MyPrsReport` with `apiRequests`; `M/prs/MyPrsFetcher.java`

### Rendering

- [X] T031 [P] [US1] `TableTest`: wraps to width, rows grow, nothing truncated, OSC-8 sequences don't count toward width; `T/render/TableTest.java`
- [X] T032 [US1] `Table` (column widths, word wrap, hard-break long words) and `TerminalInfo` (`--width`, `$COLUMNS`, `stty size` on `/dev/tty` with 500 ms timeout, 120; TTY via `System.console().isTerminal()`); `M/render/Table.java`, `M/render/TerminalInfo.java`
- [X] T033 [US1] `TtyRenderer` (OSC-8 links), `MarkdownRenderer`, `JsonRenderer` (schema `morning.my-prs/1`, contracts/output-json.md); "No open PRs" when empty; `M/render/*.java`

### CLI and end-to-end

- [X] T034 [US1] Hand-write fixtures in the recorded shape for search, base-and-attempts and paging; `src/test/resources/fixtures/my-prs/*.json`
- [X] T035 [US1] `PrsCommand` and `AllCommand` (001: my-prs only, notes "ci, reviews, summary: not implemented yet"); `--section` filter; unsupported section types → "not supported yet (planned in feature NNN)"; exit codes and messages per contracts/cli.md; `M/cli/PrsCommand.java`, `M/cli/AllCommand.java`
- [X] T036 [US1] `PrsCommandTest` (`@QuarkusMainTest` + WireMock): US1 scenarios 1–4, US3 scenarios 1–4 (no GitHub request on config error), "No open PRs", `--format md|json`, SC-001 (`apiRequests <= 3`), SC-003 (sentinel token absent from stdout, stderr and logs); `T/cli/PrsCommandTest.java`

**Checkpoint**: `./mvnw verify` green; `morning prs` usable.

---

## Phase 5: Polish

- [X] T037 Update `docs/architecture.md` (Implemented column; base lookup per R4), `ROADMAP.md` status, `AGENTS.md` commands and lessons learned
- [X] T038 Manual live run per quickstart.md (read-only; 2026-11-16: 17 PRs, 2 requests)

---

## Phase 6: Follow-up after the first live run (research R11, approved 2026-11-16)

- [X] T039 [US1] `CANCELLED` outcome: not a failure, shown in the CI column and as `cancelled` in JSON; `M/prs/Outcome.java`, `M/render/MyPrsView.java`, `M/render/JsonRenderer.java`
- [X] T040 [US1] Rule A (my other PRs, same repo and base, different head; ≥ 1 failure, failures ≥ passes) and rule C (others' recent open PRs, only when A has no peers; ≥ 2 failures, failures ≥ passes) as `UNRELATED_FAILS_ON_OTHER_PRS`, between "fails on base" and "likely flaky"; `M/prs/FailureClassifier.java`, `M/prs/Peers.java`, `M/prs/PeerPr.java`
- [X] T041 [US1] `repository { id }` in `my-prs.graphql`; `others: nodes(ids: $repoIds)` in `base-and-attempts.graphql`, with repo IDs only where rule C applies; `M/prs/MyPrsFetcher.java`, `M/prs/PrJson.java`
- [X] T042 [US1] Unit tests (A, C thresholds, base/head/state filters, precedence, cancelled) and e2e fixtures #8, #9 (US1 scenarios 6–8); `T/prs/*`, `T/cli/PrsCommandTest.java`, `src/test/resources/fixtures/my-prs/`
- [X] T043 Docs: spec FR-003 and scenarios 6–8, data model, research R11, JSON contract, architecture
- [X] T044 [US1] 14-day recency window for peer results (A and C) and no ties for C: `completedAt`/`createdAt` in the check fragments, `CheckContext.at`, `Peers.enough`/`withinWindow`; unit tests and fixture #104 (research R11, refinements)

---

## Phase 7: User Story 2 – Is a CI failure caused by my change? (P3)

**Goal**: for failing checks the rules leave `NOT_ANALYSED`, one cached `fast` call per (PR,
failure signature) gives `related` / `not related` / `unsure` with a confidence and a reason;
a `not related` + `HIGH` verdict counts as unrelated for the sort, the actions and the summary.

**Independent test**: with WireMock for GitHub and the LLM, `morning prs` makes one call for
two checks sharing a signature, shows `<verdict> (<confidence>) [1]` and the reason under
`Verdicts (LLM):`; a second run makes no call; `--no-llm` shows "not analysed" and the US1 order.

### Shared plumbing (no behaviour change)

- [X] T045 [US2] Extract `FailureAnalyser.signatures(…)`, `download(…)` and `toSignature(…)` into `M/ci/JobExcerpts.java` (cache `Kind.EXCERPTS` by job ID, at most 4 downloads at a time, expired log → `Optional.empty()`); `FailureAnalyser` delegates to it. All 002 tests stay green unchanged (research R13)
- [X] T046 [P] [US2] `ActionsFetcher.job(String repo, long jobId)`: `GHRepository.getWorkflowJob(id)`, registers the job so `knows`/`log` work, returns a `Job` record (`runId` from the job); 404 → `Optional.empty()`; `M/github/actions/ActionsFetcher.java`, test in `T/github/actions/`
- [X] T047 [P] [US2] `ReadOnlyGitHubGateway.prFileDiff(String repo, int number, String path)`: hub4j `getPullRequest(number).listFiles()` → the file whose `getFilename()` equals `path` → `getPatch()`, "capped at 16 KB" (`FILE_BYTES`) and passed through `SecretPatterns.redact`; unknown path → `IllegalArgumentException`; `M/github/gateway/ReadOnlyGitHubGateway.java`
- [X] T048 [US2] Add `GHRepository.getWorkflowJob`, `GHRepository.getPullRequest`, `GHPullRequest.listFiles`, `GHPullRequestFileDetail.getFilename`, `GHPullRequestFileDetail.getPatch` to `HUB4J_ALLOWED` in `T/arch/ReadOnlyBoundaryTest.java`; confirm the rule still fails on a mutator (research R15). *Done:* only the 3 methods with parameters or without a `get` prefix need entries (`getWorkflowJob`, `getPullRequest`, `listFiles`); zero-argument getters are already allowed by the rule. The diff call lives in `ActionsFetcher.prFilePatch`, the only hub4j user
- [X] T049 [P] [US2] `Kind.PR_RELATEDNESS("llm/pr-relatedness")` and `Entries.RelatednessEntry(inputHash, related, confidence, reason, model, inputTokens, outputTokens, at)` in `M/cache/CacheStore.java`, `M/cache/Entries.java`; round-trip case in `T/cache/CacheStoreTest.java`
- [X] T050 [P] [US2] Default `llm.max-calls` 15 → 30 in `M/config/LlmSettings.java` (`DEFAULT` and the null default) and the `--max-llm-calls` help text in `M/cli/GlobalOptions.java`; `examples/zakkak.yaml` `max-calls: 15` → `30` (it overrides the default) and the assertion in `T/config/ConfigLoaderTest.java`; update any other test asserting 15; remind the maintainer to update `~/.config/morning/config.yaml` (research R12)

### Data

- [X] T051 [US2] `CheckFields` gains `id` and `databaseId` (CheckRun) and `description` (StatusContext) in `src/main/resources/graphql/my-prs.graphql` and `pr-checks-page.graphql` (each document has its own copy of the fragment; `base-and-attempts.graphql` is unchanged, base checks don't need the fields); `CheckContext` gains `databaseId: Long?`, `nodeId: String?`, `description: String?` (data-model.md "US2 additions"); `MyPrsFetcher` maps them; existing fixtures still parse (fields absent → null)
- [X] T052 [US2] New `src/main/resources/graphql/pr-relatedness.graphql` (`query PrRelatedness($prIds: [ID!]!, $checkIds: [ID!]!)`: `nodes(ids: $prIds)` → `... on PullRequest { id changedFiles files(first: 100) { nodes { path additions deletions } } }`; `nodes(ids: $checkIds)` → `... on CheckRun { id title summary text }`), a `Query` enum entry, and `MyPrsFetcher.relatednessContext(prIds, checkIds)` returning changed files per PR and text per check run (*done:* as `prs.RelatednessContext`); `T/github/GraphQLDocumentsTest.java` validates it against the vendored schema (research R14, R15)
- [X] T053 [P] [US2] `M/prs/Relatedness.java`: `Relatedness(State state, Source source, Related related, Confidence confidence, String reason)` with `State = ANALYSED | NOT_ANALYSED | NOT_ANALYSED_BUDGET | NOT_ANALYSED_NO_LOG | NOT_ANALYSED_UNREADABLE | NOT_ANALYSED_LLM_ERROR`, `Source = FRESH | CACHED`, `Related = RELATED | NOT_RELATED | UNSURE`, `Confidence = LOW | MEDIUM | HIGH`; "only when ANALYSED" for source/related/confidence/reason; `label()` for the cell (`related (high)`, `not analysed (budget)`, `not analysed (no log)`, `not analysed (unreadable answer)`, `not analysed (LLM error)`, `not analysed`); constant `NOT_ANALYSED`
- [X] T054 [US2] `CheckFailure` gains `signature: FailureSignature?` and `verdict: Relatedness` (default `Relatedness.NOT_ANALYSED`, keeping the 3-argument constructor) and `unrelated()` = `failureClass.unrelated() || verdict is NOT_RELATED with HIGH confidence` (R19); `PrSorter` uses `CheckFailure.unrelated()` for `CI_FAILURE` and `FIX_CI`, and exposes a re-sort of a `MyPrsReport`; `MyPrsReport` gains `llm: LlmUsage?` (null by default); `M/prs/CheckFailure.java`, `PrSorter.java`, `MyPrsReport.java`. Tests in `T/prs/PrSorterTest.java`: HIGH not-related → OTHER and no `fix CI`; MEDIUM, LOW or UNSURE → stays CI_FAILURE; `LIKELY_FLAKY` unchanged

### LLM call

- [X] T055 [P] [US2] Records in `M/llm/`: `ChangedFile(path, additions, deletions)`, `PrRelatednessInput(repo, number, title, baseRef, changedFiles "≤ 100", changedFileCount, checks, excerpt "redacted, ≤ 32 KB")`, `PrRelatednessVerdict(related, confidence, reason)` (all `String`, `@Description` like `ReviewHint`), and `PrRelatednessAnalyst` (`PROMPT_VERSION = "pr-relatedness/1"`, `analyse(input, tools)`, `model()`)
- [X] T056 [P] [US2] Prompts `src/main/resources/prompts/pr-relatedness-system.txt` and `pr-relatedness-user.txt` with every item of contracts/llm.md "System prompt, required content", including an example "unsure" answer
- [X] T057 [US2] `M/llm/PrToolScope.java` (the PR's repo and number, its listed paths, 1 call per analysis, the run-wide `AtomicInteger`) and `M/llm/PrTools.java` (`@Tool getPrDiff(String path)`; refusals `refused: <reason>` before any request; over budget `budget exhausted`); `T/llm/PrToolsTest.java`: path not listed, second call, run budget spent, gateway error → `error: …`
- [X] T058 [US2] `M/llm/LangChainPrRelatednessAnalyst.java` and `PrRelatednessAiService.java` over the named model `fast`, a fresh `MessageWindowChatMemory` per call, tools attached; modelled on `LangChainReviewHintAnalyst`/`LangChainRootCauseAnalyst`
- [X] T059 [P] [US2] Normalisation helpers (*done:* `M/prs/RelatednessAnswers.java`, tests in `T/prs/RelatednessAnswersTest.java`; `yes`/`no`/`unrelated` also accepted): `related` (case/space/underscore-insensitive `related`, `not related`, `unsure`; anything else → `UNSURE`), `confidence` (anything else → `LOW`), `reason` "at most 2 sentences"; unit tests for `"medium"`, `""`, `"N/A"`, `"Not_Related"`

### Service

- [X] T060 [US2] `M/prs/RelatednessService.java` `resolve(MyPrsReport, budget, toolBudget, prior error)` → `Outcome(report, calls used, Optional<LlmError>)`:
  1. pick checks with class `NOT_ANALYSED`;
  2. signatures: Actions check runs (`app` `github-actions`, `databaseId` set) via `ActionsFetcher.job` + `JobExcerpts`; other check runs from `title`/`summary`/`text` "8 KB cap", status contexts from `description`, hashed with `SignatureNormaliser` (R14); none → `NOT_ANALYSED_NO_LOG`;
  3. one `pr-relatedness.graphql` request for the PRs and check runs left, only if any;
  4. group per (PR, signature hash) in PR rule order, then check order (R17);
  5. per group: cache `Kind.PR_RELATEDNESS` with key `sha256(PROMPT_VERSION, model, repo, number, headSha, signatureHash)` (R16) → `CACHED`; after a provider error → `NOT_ANALYSED_LLM_ERROR`; over budget → `NOT_ANALYSED_BUDGET` and a warning `N failures not analysed (budget B)`; else one call, with every string field of `PrRelatednessInput` (title, paths, check names, excerpt) passed through `SecretPatterns.redact`, `OutputParsingException` → `NOT_ANALYSED_UNREADABLE` (call counted, run goes on), other `RuntimeException` → `LlmErrors.classify`, stop;
  6. write verdicts back to every check of the group, re-sort, attach `LlmUsage`
- [X] T061 [US2] `T/prs/RelatednessServiceTest.java` with a fake analyst, fake actions and an in-memory cache: two checks one signature → one call; cache hit → 0 calls; budget 1 with 2 signatures → one `NOT_ANALYSED_BUDGET` and the warning; expired log → `NOT_ANALYSED_NO_LOG`, no call; unreadable answer → that group only; provider error → later groups `NOT_ANALYSED_LLM_ERROR`, error returned once; rule-classified checks never sent; input contains no sentinel token after redaction

### Render, wiring, summary

- [X] T062 [P] [US2] `M/render/MyPrsView.java`: cell lines `<verdict label> [n]: <names>` grouped by (class, verdict state, signature), `NAMES_PER_CLASS` still applies; numbering in table order, shared by checks of one signature; footer `Verdicts (LLM):` then `[n] <repo>#<number>, <k> check(s): <verdict> (<confidence>). <reason>`, then `note: …` warnings and `CiStatusView.llmLine`; used by `TtyRenderer` and `MarkdownRenderer` (contracts/cli.md "US2 additions")
- [X] T063 [P] [US2] `M/render/JsonRenderer.java`: per failure `verdict` (`state`; when `ANALYSED` also `source`, `related`, `confidence`, `reason`, `signature`, `ref`) and top-level `llm` (as for ci-status, `null` without LLM); `group`/`actions` already reflect R19; update `specs/001-my-prs/contracts/output-json.md` only if the shape differs
- [X] T064 [US2] `M/cli/SectionRunner.java`: for a `MyPrsSection` with the LLM in use, open `ActionsFetcher` if needed, run `RelatednessService` before rendering with the run's budget and a run-wide tool counter, print the error once as `morning: <LlmError.message("relatedness verdicts")>` (exit 1, table still printed), and hand `budget − used` to the root causes, then hints and summary (R17); add the report's `llm` to the run usage; `M/cli/LlmKeyCheck.java` `needed(…)` includes `MyPrsSection` (R18), with a case in `T/cli/LlmKeyCheckTest.java`. *Done:* `RootCauseService` gains an optional prior error (no calls after a relatedness provider error, not reported twice); the tool counter for `getPrDiff` is its own (1 × the calls left), not shared with 002's; US1 launches in `PrsCommandTest` pass `--no-llm`
- [X] T065 [P] [US2] `M/summary/SummaryBuilder.java`: `my-ci-failures` skips failures whose saved `verdict` is `NOT_RELATED` + `HIGH` as well as `UNRELATED_*` classes; case in `T/summary/SummaryBuilderTest.java`

### End to end

- [X] T066 [US2] Fixtures in `src/test/resources/fixtures/my-prs/`: a PR with 3 `NOT_ANALYSED` Actions checks (2 sharing a log signature), one with an expired log (HTTP 410), one non-Actions check run with summary text; REST job and log responses; `pr-relatedness` GraphQL response; Anthropic responses (related/high, not related/high, unreadable) in the recorded response shape used by `CiCommandTest`
- [X] T067 [US2] `T/cli/PrsVerdictsTest.java` (*done:* a new class, since the setup differs from US1's; `@QuarkusMainTest`, WireMock for GitHub and `quarkus.langchain4j.anthropic.base-url`, own `morning.cache-dir`): US2 scenario 1 (one LLM request for the shared signature, cell and `Verdicts (LLM):` list), scenario 2 (second launch: 0 LLM requests, 0 log downloads), scenario 3 (HIGH not related → rest group, no `fix CI`; MEDIUM → stays); `--no-llm` (no LLM or REST request, US1 output); no key → exit 2; 401 from the LLM → one message, exit 1, table printed; budget 1 → `not analysed (budget)` and the note; SC-003 over stdout, stderr and every recorded LLM request body; the fixture run's GitHub request count (GraphQL + REST) matches research R13 (1 extra GraphQL, 2 REST per uncached job)
- [X] T068 [US2] *Done in* `T/cli/PrsVerdictsTest.java` with `CiCommandTest.stubAnthropic(wiremock, fixtures)` and `config/prs-ci-e2e.yaml`, budget 3: prs uses 2, CI gets 1: `morning all` spends the budget on relatedness first and passes the rest to CI root causes (budget 2: prs uses 1, ci gets 1)

### Close-out

- [X] T069 `docs/architecture.md`: LLM table row (`fast`; input as in contracts/llm.md; output with `confidence`), tools table (`getPrDiff(path)`, 1 per analysis), budget order, default 30, My-PRs step 2 (verdicts) and step 3 (R19), cache table row, GitHub access rows (`pr-relatedness.graphql`, `getWorkflowJob`, PR diff), "Implemented" column; `README.md` status if needed
- [X] T070 `ROADMAP.md` (row 1 → implemented, awaiting the live run and review; "done" after merge), spec status line, and AGENTS.md lessons learned from implementation
- [X] T071 Live run per `specs/001-my-prs/quickstart.md` "US2" with the maintainer's key (read-only): first run calls and tokens, second run fully cached; record the numbers in research.md (R12 follow-up)
  *Done:* 2026-11-26, research R22: 6 calls (26,007 / 915 tokens), then 0 calls and 6 cached.

---

## Dependencies

- Phase 1 → Phase 2 → US3 → US1 → Polish.
- US2 (Phase 7): T045–T050 first (T046, T047, T049, T050 in parallel; T048 after T046–T047);
  then T051–T054 (data) and T055–T059 (LLM) in parallel; T060 needs both; T061 with T060;
  T062–T065 need T054 and T060; T066–T068 need everything; T069–T071 last (T071 needs the
  maintainer's key).
- Within US1: T018–T024 (GitHub) and T025–T029 (analysis) and T031–T033 (render) are
  independent of each other; T030 needs T023 and T029; T035–T036 need everything.

## Parallel examples

- US3: T009, T010, T011–T014, T016 together; then T015, T017.
- US1: T018, T020, T021, T025, T026, T027, T028, T031 together.
- US2: T046, T047, T049, T050; then T053, T055, T056, T059 alongside T051–T052; then T062, T063, T065.

## Implementation strategy

MVP is the whole of this feature (US3 + US1): neither story is useful alone. Commit locally
after each phase.

US2 is an increment on the merged MVP: it is useful once T060–T064 land, since the
`--no-llm` path is unchanged. Commit locally per task.
