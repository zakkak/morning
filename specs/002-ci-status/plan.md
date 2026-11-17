# Implementation Plan: CI status for configured repositories

**Branch**: `002-ci-status` | **Date**: 2026-11-16 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/002-ci-status/spec.md` (clarified and approved
2026-11-16)

## Summary

Deliver `morning ci`. For each `ci-status` section it shows one row per failed job in the
window, with:

- whether the failure is new, seen before, or seen before with a different failure;
- the job's tracking issue and the known issues referenced from it, each with its status;
- an LLM root cause, only for failure signatures nobody has seen yet.

The feature also builds the parts that later features reuse:

- the hub4j Actions client and its read-only boundary;
- the cache and per-section state;
- the LLM boundary: the `deep` model, per-analysis tools behind a read-only gateway,
  redaction, a per-run budget, and a verdict cache.

**Technical approach** (see [research.md](research.md)):

1. **Runs:** one paged REST listing with a 24h slack, filtered client-side.
2. **Groups** by (`workflow_id`, branch).
3. **Previous runs:** looked up once per failing branch.
4. **Jobs** of the latest attempt.
5. **Excerpts:** the Mandrel updater's `processFailedJob` filter, followed by a normalised
   SHA-256 signature.
6. **Tracking issues:** from logged workflow inputs, mapped by the updater's job-name
   prefix rule, generalised through configuration.
7. **Known issues:** two aliased GraphQL requests per section.
8. **Root cause:** an LLM call only for signatures the cache doesn't know, in budget order.

## Technical Context

**Language/Version**: Java 25

**Primary Dependencies**:

- Already present: Quarkus 3.40.1.2, `quarkus-picocli`, `quarkus-smallrye-graphql-client`,
  Jackson YAML, `quarkus-hibernate-validator`.
- New:
  - `io.quarkiverse.githubapi:quarkus-github-api:1.330.0` (hub4j 1.330; R7);
  - `io.quarkiverse.langchain4j:quarkus-langchain4j-anthropic` 1.13.4, through the
    platform member BOM `io.quarkus.platform:quarkus-langchain4j-bom:3.40.1.2`
    (R9, ADR-0010).

**Storage**: JSON files under `$XDG_CACHE_HOME/morning` (R8). No database.

**Testing**: unchanged from 001 (`quarkus-junit`, WireMock 3.13.2, ArchUnit 1.5.1,
graphql-java). WireMock now also serves the GitHub REST API and the Anthropic Messages API.

**Target Platform**: Linux and macOS, JVM

**Project Type**: CLI

**Performance Goals**: `morning ci --no-llm` in under 60 s on a typical Mandrel day (SC-003);
2 GraphQL requests per section for known-issue status (SC-002); no LLM call for a recurring
signature (SC-001)

**Constraints**:

- read-only toward GitHub and every other service;
- the LLM gets no credentials, has allowlisted tools only, and sees only redacted input;
- no network in tests;
- nothing user-specific in `src/main`.

**Scale/Scope**:

- per section and day: about 10 runs, up to 200 jobs per run, 5–15 failed jobs, and 2–4 MB
  per log;
- 1–3 `ci-status` sections.

No `NEEDS CLARIFICATION` remains; research resolves every unknown.

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| Principle / constraint | How this plan complies | Status |
|---|---|---|
| I. Deterministic first | Windowing, grouping, novelty, job→issue mapping, reference extraction, status rules, signatures and matching are all code. The only LLM use is the root cause of an unmatched signature, which the spec names (US3) together with its reason. | ✅ |
| II. LLM isolation | Credentials: the token stays in `GitHubCredentials` and is read only by the two client producers (ArchUnit); the Anthropic key is read by Quarkus config only, never by our code. Tools: `CiTools` → `ReadOnlyGitHubGateway`, limited to the section's `repo` plus `related-repos`, job IDs from this run, output caps, 5 tools per analysis, and the per-run call budget. Every string sent is redacted. The prompt says the inputs are untrusted, and confidence is shown. Each call is independent and returns a record. | ✅ |
| III. Read-only | hub4j: an allowlist ArchUnit rule over every called `org.kohsuke.github` method, and hub4j confined to `github.actions`. GraphQL: new named documents only (tracking, status, three tool queries), validated against the schema, rejected if they contain a mutation, with LLM-chosen values passed as variables. | ✅ |
| IV. Token frugality | Excerpts of 32 KB or less, never raw logs. A verdict cache keyed by signature, candidates, prompt version and model. Token usage reported per section and per run. | ✅ |
| V. Offline, `--no-llm` | `--no-llm` produces complete tables. Without a key, `--no-llm` works, and a run that needs the LLM stops with a clear error (exit code 2) before any API call (R9). WireMock serves GitHub REST, GraphQL and Anthropic. No live tests. | ✅ |
| VI. Simplicity, reuse, latest stable | Reuses the updater's prefix and excerpt logic, 001's `Table`, `GraphQLQueries` and `SecretPatterns`, and Jackson for the cache. langchain4j 1.13.4 is the platform-pinned version, which is "latest stable" for platform extensions (constitution 1.0.1, ADR-0010). hub4j 1.330 is the latest stable but older than 6 months, an exception already recorded in ADR-0004. No new library besides the two the ADRs name. | ✅ (ADR-0004 exception) |
| Configuration constraint | New fields only widen read scope (`related-repos`) or describe mappings. Nothing enables writes. Secret-value checks still apply. | ✅ |
| Secrets, TLS, logging | Default TLS for all three clients. hub4j does not forward `Authorization` on the log redirect (verified, R7). No headers or keys are logged, and both sentinels are tested. | ✅ |

**Post-design re-check (after Phase 1):** ✅ No violations.

- The `tracking` config schema changes (R4). That is a cross-cutting change, so it gets
  ADR-0009 (written and approved during planning), which supersedes the `workflow-inputs`
  paragraph of ADR-0008.
- The langchain4j version follows the platform BOM. That is recorded in ADR-0010, which
  supersedes ADR-0002's version, and in constitution 1.0.1 (PATCH; approved 2026-11-16).
- The cache layout drops raw logs (R8). That is a design change recorded in
  `docs/architecture.md`; it stays within Principle IV.

## Project Structure

### Documentation (this feature)

```text
specs/002-ci-status/
├── spec.md
├── plan.md              # this file
├── research.md          # Phase 0
├── data-model.md        # Phase 1
├── quickstart.md        # Phase 1
├── contracts/
│   ├── cli.md           # `ci`, new options, output layout, messages
│   ├── config.md        # ci-status schema (tracking.issues)
│   ├── output-json.md   # schema "morning.ci-status/1"
│   └── llm.md           # root-cause service, tools, limits
└── tasks.md             # Phase 2 (speckit-tasks)
```

### Source Code (repository root)

```text
pom.xml                                # + quarkus-github-api 1.330.0, platform langchain4j BOM + anthropic
src/main/java/net/zakkak/morning/
├── cli/            # + CiCommand, LlmKeyCheck; MorningCommand: --since, --refresh, --max-llm-calls;
│                   #   SectionRunner dispatches by section type (sealed SectionReport)
├── config/         # CiStatusSection.Tracking → {strategy, inputsJob, issues}; TrackedIssueKey;
│                   #   SecretPatterns.redact()
├── github/         # + ActionsClientProducer (token → hub4j only); Query: + TRACKING_ISSUES,
│   │               #   ISSUE_STATUS, TOOL_ISSUE, TOOL_SEARCH_ISSUES, TOOL_FILE
│   ├── actions/    # ActionsFetcher (runs, jobs, logs; retries; records out; the only hub4j user)
│   └── gateway/    # ReadOnlyGitHubGateway (allowlist checks, caps, redaction; used by LLM tools)
├── cache/          # CacheStore (JSON, atomic writes, 30-day prune), State
├── ci/             # CiStatusRunner (pipeline), RunWindow, RunGrouper, Novelty rules,
│                   #   LogExcerpter + SignatureNormaliser, TrackingResolver (prefix/inputs),
│                   #   ReferenceExtractor, KnownIssueClassifier, RootCauseService (budget,
│                   #   cache, order), CiStatusReport + records
├── llm/            # CiRootCauseAnalyst (AI service), CiTools (@Tool), ToolScope, LlmBudget,
│                   #   verdict/input records
└── render/         # SectionReport (sealed), CiStatusView; Tty/Markdown/Json renderers + ci overloads
src/main/resources/
├── application.properties             # + morning.github.api-url, morning.cache-dir, langchain4j named models
├── graphql/        # + tracking-issues, issue-status, tool-issue, tool-search-issues, tool-file
└── prompts/        # ci-root-cause-system.txt, ci-root-cause-user.txt
src/test/java/net/zakkak/morning/
├── arch/           # ReadOnlyBoundaryTest: + hub4j method allowlist; token readers = 2 producers;
│                   #   llm package does not depend on github clients except via gateway
├── ci/             # SignatureNormaliserTest, TrackingResolverTest, ReferenceExtractorTest,
│                   #   KnownIssueClassifierTest, RunGrouperTest, RootCauseServiceTest (fake ChatModel)
├── llm/            # CiToolsTest (refusals make no request, caps, redaction, budget)
├── cache/          # CacheStoreTest
└── cli/            # CiCommandTest (@QuarkusMainTest + WireMock REST/GraphQL/Anthropic)
src/test/resources/
├── fixtures/ci-status/                # runs, jobs, logs (trimmed), GraphQL, anthropic responses + README
└── config/                            # ci-e2e.yaml, ci-bad-*.yaml
examples/zakkak.yaml                   # tracking.issues per R4; + Karm/mandrel-integration-tests in related-repos
docs/adr/0009-…, 0010-…                # already written during planning
```

**Structure Decision**: a single module, as in 001. The new feature package is `ci`. The
shared capabilities go in new packages (`cache`, `llm`, `github.actions`,
`github.gateway`), because 001 US2, 003 and 004 reuse them. `render` gains a sealed
`SectionReport` so that `SectionRunner` stops being specific to my-prs.

## Delivery order (input for speckit-tasks)

Tests come with each step.

1. **Dependencies and boundary:**
   - pom (hub4j extension, the platform's langchain4j member BOM, and anthropic);
   - `application.properties`, with the API-key placeholder (startup only), the named
     `deep` and `fast` models, and the base-URL properties for tests;
   - `LlmKeyCheck` and its pre-flight use in `SectionRunner` (exit code 2 when the LLM is
     needed and the key is missing);
   - the ArchUnit hub4j allowlist and token-reader rules;
   - `./mvnw verify` stays green with `--no-llm` and no key; `morning prs` needs no key.
2. **Config (US1/US2):**
   - the new `Tracking` and `TrackedIssueKey` records and their validation;
   - `examples/zakkak.yaml` updated;
   - ConfigLoader tests, including the old `issue-keys` being rejected;
3. **Cache:** `CacheStore`, `State`, pruning, `--refresh`.
4. **Actions fetch (US1):**
   - `ActionsClientProducer` and `ActionsFetcher` (runs window, previous runs per branch,
     paged jobs, logs with 410 and 502 handling);
   - WireMock REST fixtures.
5. **Analysis (US1):**
   - `RunWindow` (state, `--since`, 24h) and `RunGrouper` (forks, filters, skipped and
     cancelled runs);
   - `LogExcerpter` and `SignatureNormaliser`;
   - novelty, collapsing and the footer.
6. **CLI and render (US1):**
   - `CiCommand`, `AllCommand` running ci sections, and the `SectionRunner` dispatch;
   - `CiStatusView` and the tty, md and json renderers;
   - `CiCommandTest` for the US1 scenarios and edge cases (MVP checkpoint).
7. **Tracking and known issues (US2):**
   - `TrackingResolver`, `ReferenceExtractor`, `tracking-issues.graphql`,
     `issue-status.graphql`, `KnownIssueClassifier`;
   - US2 scenarios and SC-002.
8. **LLM boundary (US3):**
   - `SecretPatterns.redact`, `ReadOnlyGitHubGateway`, the tool GraphQL documents,
     `CiTools` and `ToolScope`;
   - `CiRootCauseAnalyst`, the prompts, `RootCauseService` (verdict cache, budget order,
     LLM error classification (key rejected, unreachable, request failed: exit code 1),
     token usage);
   - US3 scenarios, SC-001, and the sentinel checks.
9. **Close-out:**
   - `docs/architecture.md`:
     - the Implemented column;
     - the pipeline steps 1–9 per R2–R6;
     - the cache table per R8;
     - provider is build-time (R9);
     - the known limitation on fine-grained tokens (R6);
     - the Access table rows for hub4j and the tool queries;
   - `ROADMAP.md`: 002 done; 001 US2 unblocked;
   - new lessons in `AGENTS.md`;
   - the live quickstart run, with timings recorded in research R11.

## Spec alignment notes

Approved by the maintainer and applied to `spec.md` on 2026-11-16, together with FR-006b
and FR-006c (the LLM key and LLM error decisions).

- **FR-002 and edge cases:** whole-run `skipped` runs, as well as `cancelled` ones, are
  ignored both for "latest" and for "previous" (R1, R2). On graalvm/mandrel, every push
  creates skipped Nightly, Weekly and Bi-weekly runs.
- **FR-003 and the edge case "workflow YAML has none of the configured keys":** tracking
  issues are read from **logged** inputs (the inputs job's log, then the job's own log),
  not from the workflow YAML, as Mandrel's updater does (R4). The edge case becomes "the
  logs have none of the configured keys → none".
- **Key entities, CiStatusSection:** "tracking strategy and issue keys" becomes "tracking
  strategy, inputs job, and issue entries (key, repo or repo-key, job patterns)", because
  `mandrel-it-issue-number` lives in another repository (`Karm/mandrel-integration-tests`).
- **US2 "references or closes it":** with fine-grained tokens, only *closing* references
  are visible (R6). This is a documented limitation, not a spec change.

## Complexity Tracking

No constitution violations to justify. The hub4j age exception is recorded in ADR-0004.
