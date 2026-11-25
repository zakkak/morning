# Implementation Plan: Daily summary and `morning all`

**Branch**: `004-daily-summary` | **Date**: 2026-11-25 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/004-daily-summary/spec.md` (clarified 2026-11-25)

## Summary

`morning` / `morning all` already runs every configured section (001–003). This feature adds:
- saving each section's result, from every command;
- `morning summary`, which builds a prioritised to-do list from the latest saved results, with no
  GitHub request;
- the same summary at the end of `all`.

The list is rule-based: the five categories, in the `summary` section's `order`. With the LLM in
use, one cached `deep` call reorders it and adds a one-line reason per item. The links and titles
always come from our own data.

**Technical approach** (see [research.md](research.md)):

1. **Save** the existing `--format json` document of each section to `results/{hash}.json`, with
   the last error (R2).
2. **Build items** per category from those documents (R3).
3. **Rank** with one `deep` call over ids only, cached by input hash (R5).
4. **Report** the run's LLM total (R6).

## Technical Context

**Language/Version**: Java 25

**Primary Dependencies**: no new ones. Quarkus 3.40.1.2, `quarkus-picocli`, Jackson,
`quarkus-langchain4j-anthropic` (the named `deep` model).

**Storage**: the cache directory, plus `results/` (its own store, not touched by `--refresh`) and
`llm/summary/`.

**Testing**: as before. `SummaryCommandTest` is a `@QuarkusMainTest` with WireMock GitHub and
Anthropic stubs, and a temp cache dir.

**Target Platform**: Linux and macOS, JVM

**Project Type**: CLI

**Performance Goals**: SC-001, 5 LLM calls or fewer when warm; SC-002, about 348k tokens or fewer
per typical `all` (baseline 1.74M, R1). `summary` makes no GitHub request, so it is fast.

**Constraints**: read-only; the summary call has no tools and gets ids, titles, states and
one-line reasons only (FR-003); no network in tests.

**Scale/Scope**: about 30 items, 3–4 source sections.

No `NEEDS CLARIFICATION` remains.

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| Principle / constraint | How this plan complies | Status |
|---|---|---|
| I. Deterministic first | Saving, the categories, the order and the rule list are code, and the rule list is complete without the LLM. The one LLM use, the prioritised list (US2), is named in the spec, and Principle I lists "writing a prioritised summary" as judgement. | ✅ |
| II. LLM isolation | No tools, and no path to a credential. The input is ids, titles, states and reasons, redacted; titles are declared untrusted. The output holds ids and reasons only, so links and titles are ours. Each call is independent, with a fresh memory. The ranking is a priority judgement, not a claim about facts, so it is labelled as LLM output with no confidence (constitution 1.0.2). | ✅ |
| III. Read-only | `summary` makes no GitHub request (a test checks it). No new GitHub access. | ✅ |
| IV. Token frugality | About 3k tokens of input or less, cached by input hash, one call per run at most, and the run total is reported (FR-004). | ✅ |
| V. Offline, `--no-llm` | The rule list is the full output without the LLM. All tests use WireMock. | ✅ |
| VI. Simplicity, reuse | Reuses the JSON documents as the storage format, `CacheStore.write`, `LlmErrors`, `SecretPatterns`, `Table` and the 003 hint patterns (lenient strings, unreadable answers). No new dependency. | ✅ |
| Configuration | `summary.order` already exists. Nothing new. | ✅ |

**Post-design re-check:** ✅. Two notes:
- The `deep` model's `max-tokens` goes from 2048 to 4096 (R5). Root causes run on the same model
  and only gain headroom.
- `docs/architecture.md`'s cache row `runs/{date}.json` becomes `results/{key}.json` (R2): a design
  update, with no ADR needed.

## Project Structure

### Documentation (this feature)

```text
specs/004-daily-summary/
├── spec.md, plan.md, research.md, data-model.md, quickstart.md
├── contracts/ (cli.md, output-json.md, llm.md)
└── tasks.md             # speckit-tasks
```

### Source Code

```text
src/main/java/net/zakkak/morning/
├── summary/        # ResultStore, SavedResult, SummaryBuilder (rules, R3), SummaryService (LLM, R5),
│                   #   Item, Source, Ranked, SummaryReport, RunTotal
├── llm/            # + Summariser, SummaryAnalyst, LangChainSummaryAnalyst, SummaryInput*, SummaryVerdict*
├── cache/          # Kind.SUMMARY; Entries.SummaryEntry
├── cli/            # + SummaryCommand; SectionRunner: save each section's JSON document (also on
│                   #   failure), summary at the end of all; PLANNED loses summary; LlmKeyCheck: summary
├── render/         # SummaryView; Tty/Markdown/Json overloads (morning.summary/1); the LLM total line
src/main/resources/
├── application.properties   # deep max-tokens 4096
└── prompts/                 # summary-system.txt, summary-user.txt
src/test/java/net/zakkak/morning/
├── summary/        # ResultStoreTest, SummaryBuilderTest, SummaryServiceTest
└── cli/            # SummaryCommandTest; PrsCommandTest's "not supported yet" case for summary goes
src/test/resources/
├── fixtures/summary/        # saved results for the three types + anthropic summary response
└── config/                  # summary-e2e.yaml, summary-order.yaml
```

## Delivery order (input for speckit-tasks)

1. **Saving** (US1): `ResultStore` with tests. `SectionRunner` saves every section's JSON
   document, and a failure keeps the last one. The existing e2e tests stay green.
2. **Rules** (US1): `SummaryBuilder` over saved documents: the five categories, the order and its
   omitted categories, top 5 reviews, sources and ages.
3. **CLI and render** (US1): `SummaryCommand`, the summary at the end of `all`, `SummaryView`, tty,
   md and json, `Nothing to do.`, and the exit-2 case. `SummaryCommandTest` covers scenarios 1–3
   (MVP checkpoint, then a live `--no-llm` run).
4. **LLM** (US2): `SummaryAnalyst`, the prompts, and `SummaryService` (ids only, unknown and
   left-out ids, cache, remaining budget, errors, unreadable answers). The key check, `deep`
   `max-tokens` 4096, and tests for one call, input size, a warm rerun with 0 calls, and the
   sentinels.
5. **FR-004**: the LLM total line and `runTotal`.
6. **Close-out**:
   - `docs/architecture.md`: Implemented column, cache table, the summary section;
   - `ROADMAP.md`;
   - `AGENTS.md` lessons;
   - a live run, recorded against SC-001 and SC-002.

## Spec alignment notes

Applied 2026-11-25 from the maintainer's answers: FR-002 (every command saves; ages shown) and
SC-002 (baseline 1.74M, R1).

Plan approved 2026-11-25, including the three points below and `deep` `max-tokens` 4096. For
"`all` without a `summary` section", the maintainer chose opt-in over always printing the list.

Decisions in this plan that are not spec changes:
- **`all` without a `summary` section** prints no summary (R4).
- **Five reviews per section** in the summary (R3).
- **The LLM output is ids plus reasons;** items it leaves out are listed, never dropped (R5).

## Complexity Tracking

No constitution violations.
