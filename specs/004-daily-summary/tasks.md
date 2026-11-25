---
description: "Task list for 004-daily-summary"
---

# Tasks: Daily summary and `morning all`

**Input**: `specs/004-daily-summary/` (plan.md, spec.md, research.md, data-model.md, contracts/,
quickstart.md)

**Tests**: requested. They cover the spec's independent tests, SC-001, FR-002 (no GitHub request)
and the sentinel checks. Each step's tests come with it.

**Scope**: US1 (P1), US2 (P2). US2 ranks US1's items.

Paths: `M` = `src/main/java/net/zakkak/morning`, `T` = `src/test/java/net/zakkak/morning`,
`R` = `src/main/resources`, `F` = `src/test/resources/fixtures/summary`.

## Format: `[ID] [P?] [Story] Description`

---

## Phase 1: Setup

- [X] T001 `R/application.properties`: `quarkus.langchain4j.anthropic.deep.chat-model.max-tokens=4096`, with a comment pointing to research R5 and 003 R12. `CiCommandTest` stays green.

## Phase 2: Foundational (saving, blocks US1 and US2)

- [X] T002 [P] `M/cache/SavedResult.java` and `M/cache/LastError.java` (in `cache`, next to `StateStore`: they use its package-private `write` and `JSON`), as in data-model.md: `SavedResult(section, type, savedAt, JsonNode document, LastError lastError)`, `LastError(at, message)`.
- [X] T003 [P] `T/cache/ResultStoreTest.java`, with a temp dir:
  - `save(section, type, json, at)` then `load(section)` returns it, with `lastError == null`;
  - `fail(section, type, message, at)` keeps the last document and sets `lastError`;
  - `fail` with no previous result → `document == null`;
  - names with spaces and slashes map to distinct, stable keys (`sha256(name)[0:32]`);
  - a corrupt file → `Optional.empty()`;
  - files older than 30 days are deleted by `prune(clock)`;
  - nothing depends on `--refresh` (the store has no refresh flag).
- [X] T004 `M/cache/ResultStore.java`: `$cache/results/{key}.json`, with atomic writes through `CacheStore.write` and reads through `CacheStore.JSON`. `ResultStore.prune(clock)` deletes results older than 30 days; `SectionRunner` calls it next to `cache.prune`.
- [X] T005 `M/cli/SectionRunner.java`: always create the cache root and a `ResultStore`, not only for ci and hints. After each section's report is final (after root causes and hints), save `JsonRenderer.render(report)` parsed to a `JsonNode`, whatever `--format` is. On a section's `GitHubException`, call `fail(...)` with the printed message. Add a test to `T/cli/CiCommandTest.java` and `T/cli/ReviewsCommandTest.java`: after a run, `results/` holds one file per section, with the section's schema. In `ReviewsCommandTest`'s 403 case, `lastError` is set. **Test isolation (analysis G1):** `T/cli/PrsCommandTest.java`, and any other launch test without one, sets `morning.cache-dir` to a temp directory per test, so no test writes the real `~/.cache/morning`. Add a check: with `XDG_CACHE_HOME` and `user.home` pointed at a temp dir, a `PrsCommandTest` run leaves them empty.

---

## Phase 3: User Story 1 – Rule-based list and `morning summary` (P1) 🎯 MVP

**Goal**: `morning summary` and the end of `all` print the prioritised rule list from saved
results, in `order`, with each source's age and no GitHub request.

**Independent test**: `SummaryCommandTest` with saved-result fixtures for the three section types.

### Tests (write first)

- [X] T006 [P] [US1] Fixtures in `F/`, each a `SavedResult` file (written by the test into the temp cache under its hashed name):
  - `my-prs.json`: a `morning.my-prs/1` document with one `CHANGES_REQUESTED` PR, one `CI_FAILURE` PR (failing `lint`, `unit`; one unrelated `e2e`), one `OTHER`;
  - `ci-status.json`: a `morning.ci-status/1` document with one `NEW` failure, one `SEEN_BEFORE_DIFFERENT`, one `SEEN_BEFORE`, and known issues: one `NEEDS_OWNER` tracked by two failures (deduplicated), one `FIX_IN_PROGRESS`;
  - `reviews.json`: a `morning.review-candidates/1` document with 7 candidates and 1 blocked;
  - `README.md`: the expected items and order.

  Base them on the current renderers' output: generate each once from the existing e2e fixtures, then trim.
- [X] T007 [P] [US1] `T/summary/SummaryBuilderTest.java`, on those fixtures (research R3):
  - the default order: changes-requested, my-ci-failures, new-ci-failures, needs-owner, reviews;
  - ids `i1…` follow that order;
  - my-ci-failures has reason `failing: lint, unit` (unrelated checks left out, at most 3 names);
  - new-ci-failures lists `NEW` before `SEEN_BEFORE_DIFFERENT`, with no `SEEN_BEFORE`, and the reason `<workflow> / <branch>: <job> (new)`;
  - needs-owner holds one item for the issue tracked twice;
  - reviews holds the top 5 by score, plus `and 2 more in <section>`, and no blocked PRs;
  - `order: [reviews, needs-owner]` → reviews, needs-owner, then the other three in default order (scenario 3);
  - sources: ages, `(N days old)` past 24 h, `lastError`, `no results yet`.
- [X] T008 [US1] `T/cli/SummaryCommandTest.java` (`@QuarkusMainTest`, WireMock for GitHub and Anthropic, temp cache seeded with T006's files, `--no-llm` unless stated):
  - scenario 1: `summary --no-llm` prints the rule list (md: `| # | Category | Item | Reason |`) in the default order, and WireMock records **zero** requests;
  - scenario 3: `summary-order.yaml`;
  - scenario 2: `all --no-llm` with `summary-e2e.yaml` (my-prs from the 001 fixtures, ci-status failing with 403): the my-prs table renders, the summary's From line shows `Mandrel CI failed at … ; showing …` from the seeded result, and the exit code is 1;
  - no seeded results → `no results yet` for every source and `Nothing to do.`;
  - a config without a summary section → `summary` exits 2 with `no summary section configured`, and `all` prints no summary;
  - no GitHub token (analysis U1): surefire always sets `GITHUB_TOKEN`, so this is a plain unit test, `T/cli/SummaryWithoutTokenTest.java`. It builds a `SectionRunner` (fields set directly, as `LlmKeyCheckTest` does) whose `tokenResolver` always throws `CredentialsException`, and checks that `summary --no-llm` exits 0 and prints the list. `TokenResolver` is not changed;
  - `--format json` → the last document has `schema: morning.summary/1` (contracts/output-json.md);
  - the GitHub token sentinel never appears in the output.
- [X] T009 [P] [US1] Configs in `src/test/resources/config/`: `summary-e2e.yaml` (my-prs, ci-status `graalvm/mandrel` named `Mandrel CI`, review-candidates `quarkusio/quarkus`, summary) and `summary-order.yaml` (the same, with `order: [reviews, needs-owner]`).

### Implementation

- [X] T010 [P] [US1] Records in `M/summary/`: `Item`, `Source`, `Ranked`, `RunTotal`, `SummaryReport`, as in data-model.md.
- [X] T011 [US1] `M/summary/SummaryBuilder.java`: `SummaryReport build(SummarySection, List<Section> configured, ResultStore, Clock)`. It turns the JSON trees into items per R3 (`REVIEWS_PER_SECTION = 5`), orders them by `order` plus the omitted categories in default order, assigns ids, and builds the sources. It is pure: no GitHub, no LLM.
- [X] T012 [P] [US1] `M/render/SummaryView.java`:
  - the From line;
  - the rule table `#`, `Category`, `Item` (linked: `ref title`), `Reason`;
  - the `and N more in` rows;
  - `Nothing to do.`;
  - the footer (warnings, LLM line, total line; filled in by US2 and T021).

  Add `Tty`/`Markdown`/`Json` renderer overloads, with `JsonRenderer.SUMMARY_SCHEMA = "morning.summary/1"`.
- [X] T013 [US1] CLI:
  - `M/cli/SummaryCommand.java` (`summary`), registered in `MorningCommand`;
  - `SectionRunner`:
    - remove `summary` from `PLANNED`, which leaves it empty (delete the mechanism if nothing else uses it);
    - `summary` runs no section, so it needs no token resolution: build and render only, with the token check skipped;
    - `all` runs the sections, saves the results, then builds the summary when a summary section is configured;
    - `summary` without one → exit 2;
  - update `T/cli/PrsCommandTest.java`'s `allRunsMyPrsAndNotesUnimplementedSections`: the summary is now printed, and the case is renamed.
- [X] T014 [US1] `./mvnw verify` is green. **MVP checkpoint:** a live run of `morning --no-llm` with `examples/zakkak.yaml`, then `morning summary --no-llm` (no GitHub request). Record both in research as "R8. Live run".

---

## Phase 4: User Story 2 – LLM-ranked list (P2)

**Goal**: one cached `deep` call ranks the item ids, with a one-line reason each (research R5).

**Independent test**: with the Anthropic API stubbed in WireMock, exactly one call is made, with
input of about 3k tokens or less. A warm rerun makes none.

### Tests (write first)

- [X] T015 [P] [US2] `F/anthropic/summary.json`: a Messages response whose text is `{"items": [{"id": "i3", "why": "…"}, {"id": "i1", "why": "…"}, {"id": "i99", "why": "unknown"}]}`, plus `README.md`.
- [X] T016 [P] [US2] `T/summary/SummaryServiceTest.java`, with a fake `SummaryAnalyst` and a temp `CacheStore`:
  - the input has ids, category, ref, title, state and reason only, with titles redacted;
  - its JSON is at most 12 KB for 30 items (about 3k tokens);
  - the ranked items come in LLM order; `i99` is dropped with a warning; duplicates are dropped; left-out ids go to `unranked` in rule order;
  - `why` is trimmed to one line of at most 120 characters;
  - same input → cached (`CACHED`, no call);
  - budget 0 → `BUDGET`, with no call;
  - a prior LLM error → `LLM_ERROR`, with no call;
  - the call throws `HttpException(500)` → `LLM_ERROR` and an `LlmError`;
  - `OutputParsingException` → `UNREADABLE`, a warning, and no `LlmError`.
- [X] T017 [US2] In `SummaryCommandTest`, with an LLM key and the stub:
  - `summary` → exactly 1 Anthropic request, to `claude-sonnet-5-5` with `max_tokens` 4096;
  - the body has no excerpt text and no PR body text from the fixtures;
  - md shows `| # | Item | Why (LLM) |` with i3 first, then i1, and `Not ranked by the LLM:` listing the rest;
  - a second `summary` → 0 requests, `CACHED`;
  - `--no-llm` → the rule list, 0 requests;
  - no key → exit 2 (`LLM API key not found`);
  - Anthropic 500 → the rule list, one stderr line, exit 1;
  - both sentinels are absent from the output and request bodies.

### Implementation

- [X] T018 [P] [US2] `M/llm/`:
  - `SummaryInput`, `SummaryInputItem`, `SummaryVerdict`, `SummaryVerdictItem` (strings only);
  - `Summariser` (`@SystemMessage(fromResource = "prompts/summary-system.txt")`);
  - `SummaryAnalyst`, with `PROMPT_VERSION = "summary/1"`;
  - `LangChainSummaryAnalyst` (`@ModelName("deep")`, a fresh `MessageWindowChatMemory.withMaxMessages(4)`, no tools, the preamble from `R/prompts/summary-user.txt`).

  Write the prompts with the contracts/llm.md content.
- [X] T019 [US2] `M/cache/CacheStore.java` `Kind.SUMMARY("llm/summary")`, `M/cache/Entries.java` `SummaryEntry`. Then `M/summary/SummaryService.java`, per T016 and research R5: build the input, compute the cache key, use the remaining budget, apply the `LlmErrors.classify` / `OutputParsingException` handling, and map the verdict to `Ranked` and `unranked`.
- [X] T020 [US2] Wiring:
  - `SectionRunner` runs `SummaryService` last, with `budget − calls used so far` and the prior `LlmError`, when the LLM is on;
  - `LlmKeyCheck.needed` is also true when a summary will run with the LLM on (`all` or `summary`, with a summary section);
  - `SummaryView` renders the ranked table and the `Not ranked by the LLM:` line when `ranked` is not empty, else the rule table. In the ranked view, the reviews beyond the top 5 show once in the footer as `More reviews: N in <section>` (analysis U3);
  - JSON gets `ranked` (with `"source": "llm"`), `unranked`, `llmState` and `llm`.

---

## Phase 5: FR-004 and close-out

- [X] T021 `SectionRunner` sums `LlmUsage` over every report of the run (root causes, hints, summary) into `RunTotal`. It prints `LLM total: N calls (M cached); X input / Y output tokens` last in `all` and `summary`, also when it is 0, and adds `runTotal` to the summary JSON. Tests in `SummaryCommandTest` (the line, and its sums with a ci section and the summary).
- [X] T022 [P] `docs/architecture.md`:
  - the Implemented column (`summary`, `all` complete, `MorningConfig` all four types run);
  - the cache table (`results/{key}.json` replaces `runs/{date}.json`; `llm/summary/`);
  - the LLM table's Summary row (ids in, ids plus `why` out);
  - a "Daily summary" section with steps and the category table from research R3.
- [X] T023 [P] `ROADMAP.md`: 004 status. `AGENTS.md`: new lessons (for example, measuring the token use of a Claude Code skill run from its transcripts).
- [X] T024 Live run (read-only): `morning --no-llm`, `morning summary --no-llm`, then the maintainer's LLM run twice. Record calls and tokens against SC-001 and SC-002 in research "R8. Live run".
- [X] T025 Final `./mvnw verify`. Commit locally per task (`Assisted-By: Claude Code claude-opus-5-5`).

---

## Dependencies and execution order

- **Phase 1 → 2 → US1 → US2 → Phase 5.**
- **Blocking tasks:**
  - T004 blocks T005 and T011.
  - T005 blocks T008's `all` case.
  - T010 and T011 block T012 and T013.
  - T018 and T019 block T020.
  - T020 blocks T021.

## Parallel examples

- **Phase 2:** T002 and T003.
- **US1:** T006, T007 and T009 together; then T010 and T012.
- **US2:** T015 and T016; then T018.

## Implementation strategy

- **MVP = Phases 1–3:** `morning` and `morning summary` with the rule list, no LLM. Check live (T014) before US2.
- **Then US2 and FR-004.** Each phase ends with a green `./mvnw verify` and a local commit per task.
- **Risk:** the saved JSON shapes are the 001–003 contracts. If a category needs a field they lack (for example, the unrelated-check classes for my-ci-failures), add it to the producing renderer: additive, as the contracts allow. Don't parse the tty output.
