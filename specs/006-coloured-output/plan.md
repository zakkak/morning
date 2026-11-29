# Implementation Plan: Colours and symbols in terminal output

**Branch**: `006-coloured-output` | **Date**: 2026-11-29 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/006-coloured-output/spec.md` (approved 2026-11-29)

**Status**: Approved 2026-11-29

## Summary

`tty` output gets colours by meaning, and plain one-column symbols (`✓ ✗ ●`) in status cells,
only when colour is on: `--format tty`, stdout a terminal, `NO_COLOR` unset or empty, `TERM` not
`dumb` (research R2). Everything else stays byte-for-byte the same.

The approach reuses the way links already work (R1): views tag cells and footer lines with a
**tone** (good, warn, bad, muted, heading), and `Table`/`TtyRenderer` add the escape codes after
wrapping, so codes never count towards widths and `md`/`json` never see them. Table widths
switch from code points to terminal display width, computed with the JDK alone (R5), which also
fixes the misalignment of real titles with emoji or CJK characters (US4; ROADMAP item 13's "wide
characters").

No new dependency, no LLM use, no change to GitHub access, saved results or native registration.

## Technical Context

**Language/Version**: Java 25 (JDK 25.0.5; `Character.isEmojiPresentation`, `\X` grapheme
clusters, `Console.isTerminal()`)

**Primary Dependencies**: none new. Quarkus 3.40.1.2, picocli 4.7.7 (unchanged; not used for
colour, R3).

**Storage**: unchanged (`results/` documents are not touched, FR-005).

**Testing**: JUnit unit tests in `render` (tones per view, colour decision, display width,
stripped-equals-plain); the existing launch tests unchanged (SC-002); `./mvnw verify -Dnative`
(SC-005).

**Target Platform**: Linux terminals (the maintainer's), JVM and native.

**Project Type**: CLI

**Performance Goals**: no measurable change (width computation over a few hundred cells).

**Constraints**: plain output wherever colour is off; tests offline; no secrets involved.

**Scale/Scope**: the `render` package (about 10 classes), one call site group in
`SectionRunner`; 4 views, 6 tones, 3 symbols.

No `NEEDS CLARIFICATION` remains.

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| Principle / constraint | How this plan complies | Status |
|---|---|---|
| I. Deterministic first | Tones are a fixed mapping from values (contracts/tty-output.md); no LLM use. | ✅ |
| II. LLM isolation | Nothing new reaches the LLM. LLM output keeps its text labels; colour never replaces them (FR-003). | ✅ |
| III. Read-only | No GitHub interaction added or changed. | ✅ |
| IV. Token frugality | Unchanged. | ✅ |
| V. Offline without an LLM | `--no-llm` output gets colours like any other; tests stay offline. | ✅ |
| VI. Simplicity and reuse | Reuses the link mechanism, `TerminalInfo`'s testable-environment style and the JDK's grapheme and emoji data; no library (JLine, ICU4J, Jansi rejected, R3/R5). | ✅ |
| Configuration | No new config field. | ✅ |
| Secrets / logging | Reads only `NO_COLOR` and `TERM` with `System.getenv(name)` (allowed by the ArchUnit rule). | ✅ |
| TLS / no listeners | Unaffected. | ✅ |
| Native (ADR-0011) | No new JSON-bound type or resource (R7). | ✅ |

**Post-design re-check** (after Phase 1): unchanged, all ✅. The `Cell` and footer changes are
internal to `render`; `md` and `json` keep their output (data-model.md).

## Project Structure

### Documentation (this feature)

```text
specs/006-coloured-output/
├── spec.md
├── plan.md                # this file
├── research.md            # R1–R9
├── data-model.md          # Tone, Cell, Line, colour decision, DisplayWidth
├── quickstart.md
├── contracts/
│   └── tty-output.md      # value → tone mapping per section and column
├── checklists/
│   └── requirements.md
└── tasks.md               # next: speckit-tasks
```

### Source Code (repository root)

```text
src/main/java/net/zakkak/morning/
├── render/
│   ├── Tone.java               # new: tones, SGR codes, symbols
│   ├── Line.java               # new: footer line with a tone
│   ├── DisplayWidth.java       # new: terminal columns per grapheme cluster
│   ├── Cell.java               # + tone, lineTones, status (defaults keep call sites)
│   ├── Table.java              # display width; renderBox(width, links, colour)
│   ├── TerminalInfo.java       # + colour decision
│   ├── TtyRenderer.java        # + colour parameter; headings, empty sentences, footers
│   ├── MarkdownRenderer.java   # footers as Line.text() (output unchanged)
│   └── MyPrsView, CiStatusView, ReviewCandidatesView, SummaryView  # tones per contract
└── cli/SectionRunner.java      # passes the colour decision for tty

src/test/java/net/zakkak/morning/render/
├── DisplayWidthTest.java       # new
├── TableTest.java              # + wide characters, styled wrapping, stripped equals plain
├── TerminalInfoTest.java       # + colour decision
└── ToneMappingTest.java        # new: every contract row, per view
```

**Structure Decision**: everything stays in the existing `render` package, with the single
call-site change in `cli.SectionRunner`. No new package.

## Phases (for speckit-tasks)

1. **Display width (US4)**: `DisplayWidth`, `Table` uses it; tests with emoji, CJK, combining
   marks. Independent of colour and shippable alone.
2. **Plumbing (US2 first)**: `Tone`, `Cell` components, `Line`, colour decision, `renderBox(…,
   colour)`, `TtyRenderer`/`SectionRunner` wiring. With every tone `DEFAULT`, all output is
   unchanged: the existing suite proves US2 before any colour exists.
3. **Tones (US1)**: per view, per the contract; `ToneMappingTest`; stripped-equals-plain test.
4. **Symbols (US3)**: status cells; width tests with symbols.
5. **Close-out**: `docs/architecture.md` ("Rendering", "Known limitations": wide characters
   handled, terminal disagreements remain), ROADMAP items 7 and 13, AGENTS.md lessons, native
   verify, live check (quickstart).

An ADR is not planned: the decisions are local to `render` and reversible. If the maintainer
wants the "colour only on a terminal, never in saved results" rule recorded for later features,
it can be an ADR in the close-out.

## Complexity Tracking

No constitution violations.
