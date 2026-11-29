# Tasks: Colours and symbols in terminal output

**Input**: `specs/006-coloured-output/` (plan approved 2026-11-29)

**Prerequisites**: plan.md, spec.md, research.md, data-model.md, contracts/tty-output.md, quickstart.md

**Tests**: requested by the spec (SC-001 to SC-004 are "checked by tests").

## Format: `[ID] [P?] [Story] Description`

- **[P]**: can run in parallel (different files, no dependency on an unfinished task)
- Paths are under `src/main/java/net/zakkak/morning/` (`M/`) and `src/test/java/net/zakkak/morning/` (`T/`).
- Story order: US4 (P2) runs first, right after Phase 2, so `Table.java` measures display width
  before colour and symbols touch it. US2 comes before US1 although both are P1, because US1's
  colours need US2's colour decision.

## Phase 1: Setup

- [X] T001 Record the baseline: run `./mvnw verify > /tmp/006-baseline.txt 2>&1`, note the test count in this file's Notes, and keep the `--format tty` outputs of `T/cli/PrsCommandTest.java`, `T/cli/CiCommandTest.java` and `T/cli/PrsVerdictsTest.java` as the reference for "unchanged" (they must keep passing unmodified through Phase 5)

## Phase 2: Foundational (tones in the model, nothing visible yet)

**Purpose**: `Tone`, the new `Cell` components and `Line` exist and are carried through, with every value `DEFAULT`, so output is unchanged.

- [X] T002 [P] Create `M/render/Tone.java`: enum `DEFAULT, GOOD, WARN, BAD, MUTED, HEADING`; `style()` returns the SGR prefix (`""`, `ESC[32m`, `ESC[33m`, `ESC[31m`, `ESC[2m`, `ESC[1m`); `symbol()` returns `✓` (U+2713) for GOOD, `●` (U+25CF) for WARN, `✗` (U+2717) for BAD, null otherwise; a constant `RESET = "\u001b[0m"`; Javadoc points to research R3/R4
- [X] T003 [P] Create `M/render/Line.java`: record `Line(String text, Tone tone)`, null tone → `DEFAULT`, factory `Line.of(text)`
- [X] T004 Extend `M/render/Cell.java` with components `Tone tone`, `List<Tone> lineTones`, `boolean status` (data-model.md): null tone → `DEFAULT`; `lineTones` "has one entry per line" is checked in the `Cell.lines` factory, as for `lineUrls`; `toneOf` returns `DEFAULT` past the end of the list (mirroring `urlOf`, because `CiStatusView` strips trailing empty status lines); keep every existing constructor and factory with `DEFAULT`/empty/false; add `Cell.of(String, Tone)`, `Cell.status(String, Tone)`, `Cell.lines(List<String>, List<String>, List<Tone>)`, and `toneOf(int paragraph)` mirroring `urlOf`
- [X] T005 Change the four views' `footer(…)` to return `List<Line>` with `DEFAULT` tones in `M/render/MyPrsView.java`, `M/render/CiStatusView.java`, `M/render/ReviewCandidatesView.java`, `M/render/SummaryView.java` (`MyPrsView.verdicts` stays `List<String>`: `md` prints it on its own); update the callers in `M/render/MarkdownRenderer.java` (print `text()`) and `M/render/TtyRenderer.java`
- [X] T006 Run `./mvnw verify`: same test count as T001, all passing, no test changed

**Checkpoint**: the model carries tones; output is byte-identical.

## Phase 3: User Story 4 - Wide characters keep tables aligned (P2)

**Goal**: widths in terminal columns (research R5); needs nothing from the colour work.

**Independent Test**: tables with emoji, CJK and combining characters have equal-width lines.

- [X] T007 [P] [US4] Create `T/render/DisplayWidthTest.java`: `of("abc")` 3; `of("日本語")` 6; `of("é")` (U+00E9) 1 and `of("é")` 1; `of("✅")` 2, `of("⚠️")` (U+26A0 U+FE0F) 2, `of("⚠")` 1; `of("👍🏽")`, `of("👨‍👩‍👧")`, `of("🇬🇷")` 2 each; `of("✓ ✗ ●")` 5; `of("—−─│")` 4; a lone `́` 0; `\u001b` 0
- [X] T008 [US4] Create `M/render/DisplayWidth.java` (research R5): iterate grapheme clusters with `Pattern.compile("\\X")`; per cluster 0 when it has no visible base (only `NON_SPACING_MARK`, `ENCLOSING_MARK`, `FORMAT` or `CONTROL` code points), 2 when any code point `Character.isEmojiPresentation`, when it contains U+FE0F, or when its first code point is in the East Asian Wide/Fullwidth ranges (U+1100–115F, U+2E80–303E, U+3041–33FF, U+3400–4DBF, U+4E00–9FFF, U+A000–A4CF, U+AC00–D7A3, U+F900–FAFF, U+FE30–FE4F, U+FF00–FF60, U+FFE0–FFE6, U+20000–2FFFD, U+30000–3FFFD), else 1; plus `int fit(String s, int width)`: the end index of the longest prefix ending on a cluster boundary whose width is at most `width` (at least one cluster)
- [X] T009 [US4] Use `DisplayWidth.of` for every width in `M/render/Table.java` (`length`, `longestLine`, `longestWord`, padding); make `breakPoint` cut with `DisplayWidth.fit` and look for `/-,#.` only at cluster boundaries within that prefix; update the class Javadoc (wide characters are handled; terminals that disagree may still misalign)
- [X] T010 [P] [US4] Add tests to `T/render/TableTest.java`: rows with `日本語のタイトル`, `Fix 🐛 in ✅ checks`, `été` and a 50-character run of `日` at widths 60, 92, 120: every rendered line has the same `DisplayWidth.of` (OSC-8 stripped) and no line exceeds the width (SC-003); the long run is split without cutting a character
- [X] T011 [US4] Run `./mvnw verify`: the T001 tests pass unchanged (fixtures have no wide characters, research R6)

## Phase 4: User Story 2 - Plain output wherever colour does not belong (P1)

**Goal**: one colour decision, passed to the `tty` renderer; with colour off nothing changes.

**Independent Test**: the existing launch tests (all run with stdout not a terminal) pass unchanged; `TerminalInfoTest` covers every input of the decision.

- [X] T012 [P] [US2] Add tests to `T/render/TerminalInfoTest.java` for `colour(boolean terminal, Function<String,String> env)`: terminal + nothing set → true; not a terminal → false; `NO_COLOR=1` → false; `NO_COLOR=""` → true; `TERM=dumb` → false; `TERM=xterm-256color` → true
- [X] T013 [US2] Add `colour()` and `colour(boolean terminal, Function<String,String> env)` to `M/render/TerminalInfo.java`: `terminal && (env("NO_COLOR") is null or empty) && !"dumb".equals(env("TERM"))`, reading variables with `System.getenv(name)` only (ArchUnit rule `llmKeyPresenceIsCheckedInOnePlace`)
- [X] T014 [US2] Add a `colour` parameter to `Table.renderBox(int width, boolean links, boolean colour)` in `M/render/Table.java`; with `colour == false` the output is exactly today's. Keep `renderBox(width, links)` delegating with `false` for existing callers and tests
- [X] T015 [US2] Add a `boolean colour` parameter to the four `render` methods of `M/render/TtyRenderer.java`, passed to `renderBox`; with `false` nothing else changes
- [X] T016 [US2] In `M/cli/SectionRunner.java`'s four `case tty ->` branches, pass `TerminalInfo.colour()`; `md` and `json` branches unchanged
- [X] T017 [P] [US2] Add a test to `T/cli/PrsCommandTest.java`: with `--format tty` (stdout captured, so not a terminal) and with `--format md`, the output contains no `\u001b[` sequence (FR-004, FR-005); and a test to `T/render/TableTest.java`: `renderBox(w, false, false)` equals `renderBox(w, false)` for the sample table with tones set
- [X] T018 [US2] Run `./mvnw verify`: all T001 tests pass unchanged, plus the new ones

**Checkpoint**: US2 done; colour can now be switched on safely.

## Phase 5: User Story 1 - See what needs attention at a glance (P1) 🎯 MVP

**Goal**: tones per contracts/tty-output.md, styled after wrapping.

**Independent Test**: `T/render/ToneMappingTest.java` (every contract row) and the stripped-equals-plain test.

- [X] T019 [US1] Style in `M/render/Table.java` when `colour` is on (data-model.md, "Rendering order"): the header row uses `HEADING`; each wrapped cell line gets `tone.style() + text + RESET` around the visible text only, after padding is computed and outside the OSC-8 link codes; `DEFAULT` adds nothing; borders and padding are never styled
- [X] T020 [P] [US1] Add tests to `T/render/TableTest.java`: a two-line `BAD` cell that wraps gives a style and a `RESET` on every line, before the `│`; a cell that is a link and `GOOD` still has its OSC-8 codes and the right width; with codes removed (strip both `\u001b[…m` and OSC-8), the coloured output equals `renderBox(w, true, false)` stripped of OSC-8 (SC-004), at widths 40, 60, 80, 200
- [X] T021 [US1] Style headings, "empty" sentences and footer lines in `M/render/TtyRenderer.java` when `colour` is on: heading → `HEADING`; "No open PRs", "No failed jobs since …", "Nothing to do." → `GOOD`; "No PRs match the section's interests." → `MUTED`; footer `Line`s by their tone; each styled line ends with `RESET`
- [X] T022 [P] [US1] Set tones in `M/render/MyPrsView.java` per the contract's my-prs table: Review, CI, Merge (status cells use `Cell.status`, US3 adds the symbols), Failing checks per line (`related` → BAD, `unsure` → WARN, `not analysed…` → MUTED, others DEFAULT), Action (only `ready to merge` → GOOD, only `draft` → MUTED); footer `note:` → WARN, `LLM:` line → MUTED
- [X] T023 [P] [US1] Set tones in `M/render/CiStatusView.java` per the contract's ci-status table: New? (status), Tracked/known issues `none` → MUTED, Known issue status per line (status, through `Cell.lines` with tones; empty lines stay DEFAULT), Root cause states → MUTED; footer `All green:` → GOOD, `Cancelled:` → MUTED, `note:` → WARN, `LLM:` → MUTED
- [X] T024 [P] [US1] Set tones in `M/render/ReviewCandidatesView.java` per the contract: Size `too big (…)` → WARN, Why's LLM hint line → MUTED (per line), Matches `—` → MUTED; footer `note:` → WARN, `LLM:` → MUTED
- [X] T025 [P] [US1] Set tones in `M/render/SummaryView.java` per the contract: Category (status) `changes requested`, `my CI failure`, `new CI failure` → BAD, `needs owner` → WARN, `review` DEFAULT; the `and N more in …` row → MUTED; footer `LLM ranking: not analysed…` and the run-total line → MUTED, `note:` → WARN, `LLM:` → MUTED
- [X] T026 [US1] Create `T/render/ToneMappingTest.java` (same package, so it reaches the package-private views): one test per contract row, building small reports (reuse `T/prs/Fixtures.java` and the report records' constructors) and asserting the cell's or line's tone; an unknown/other value gives `DEFAULT` (FR-010); every footer line that existed before keeps its text (FR-002)
- [X] T027 [US1] Run `./mvnw verify`: the T001 tests still pass unchanged (colour is off in all of them)

**Checkpoint**: MVP: coloured, aligned `tty` output in a terminal.

## Phase 6: User Story 3 - Symbols for status (P2)

**Goal**: `✓ ✗ ●` in front of status cells, only with colour on.

**Independent Test**: status cells start with their symbol when colour is on, never when off; tables stay aligned.

- [X] T028 [US3] In `M/render/Table.java`, when `colour` is on and a cell has `status == true`, prefix each non-empty line whose tone has a symbol with `symbol + " "` *before* computing widths and wrapping, so the symbol counts towards the column width; MUTED and DEFAULT lines get no symbol; with colour off nothing is added
- [X] T029 [P] [US3] Add tests to `T/render/TableTest.java`: `Cell.status("approved", GOOD)` renders `✓ approved` with colour and `approved` without; a status column whose widest value gains a symbol widens by 2; every line has the same display width with symbols at widths 60, 92, 120; with style codes removed, output equals the uncoloured rendering of the same table whose status cells' text already starts with `symbol + " "` (SC-004)
- [X] T030 [P] [US3] Extend `T/render/ToneMappingTest.java`: every column marked "Status" in the contract is built with `status == true`, and no other column is
- [X] T031 [US3] Run `./mvnw verify`

## Phase 7: Polish & cross-cutting

- [ ] T032 Run `./mvnw verify -Dnative` (SC-005, FR-011); if a native-only failure appears, record it in research.md R7
- [ ] T033 Live check per `specs/006-coloured-output/quickstart.md` (JVM and native, dark and light theme, the three plain-output commands print 0); the maintainer judges readability (SC-006); record the outcome in research.md
- [X] T034 [P] Update `docs/architecture.md`: "Rendering" (tones, colour decision, display width, codes after wrapping), "Known limitations" (terminals that disagree on emoji width; fetched text is not stripped of control characters, research R9), and the "Implemented" column
- [ ] T035 [P] Update `ROADMAP.md`: item 7 done with notes; item 13 without "wide characters"; add the control-character stripping item from research R9 as an idea, after the last item
- [X] T036 [P] Add lessons to `AGENTS.md` ("Lessons learned"): display width from the JDK (`\X`, `isEmojiPresentation`) instead of code points; styles applied after wrapping, like links; any new status value needs a tone in the view and a row in contracts/tty-output.md
- [ ] T037 Final `./mvnw verify`; grep `src/main` for hardcoded names (constitution); check that `pom.xml` has no new dependency compared with `main` (`git diff main -- pom.xml`, FR-012); commit

## Dependencies

- Phase 1 → Phase 2 → Phase 3 (US4) → Phase 4 (US2) → Phase 5 (US1) → Phase 6 (US3) → Phase 7.
- US4 depends only on Phase 1 in code, but runs before US2 so that one change at a time touches
  `Table.java`; T029's width checks then use `DisplayWidth`.
- Within Phase 5: T019 → T020; T021 after T019; T022–T025 in parallel after T019; T026 after T022–T025.

## Parallel examples

- Phase 2: T002 and T003 together, then T004, then T005.
- Phase 3: T007 (tests) alongside T008, before T009.
- Phase 5: T022, T023, T024, T025 (one view each) together after T019.

## Implementation strategy

1. MVP = Phases 1–5: aligned tables, colours in a terminal, plain output everywhere else.
2. Then US3 (symbols) and US4 (wide characters), each shippable alone.
3. Commit locally per task (AGENTS.md), with the `Assisted-By` trailer.

## Notes

- Baseline test count (T001): 358 tests, all passing (2026-11-29).
