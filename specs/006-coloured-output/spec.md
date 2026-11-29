# Feature Specification: Colours and symbols in terminal output

**Feature Branch**: `006-coloured-output`

**Created**: 2026-11-28

**Status**: Approved 2026-11-29

**Input**: User description: "Colours and symbols in terminal output. Add colours, and possibly
Unicode symbols or emojis, to the text output of all sections (my-prs, ci-status,
review-candidates, summary, and `morning all`) to make it easier to scan. Output stays plain
when stdout is not a TTY or when NO_COLOR is set; `--format json` and the saved results in
`results/` stay unchanged (they are contracts read by the summary). Emojis and other wide
characters must not break column alignment in tables (see roadmap item 13, `my-prs` limits,
and docs/architecture.md "Known limitations"). Must work in the native executable too."
(ROADMAP item 7)

## Background

`morning` has three output formats: `tty` (box tables, the default when stdout is a terminal),
`md` (the default otherwise) and `json`. Every section also saves its `json` document to
`results/`, and the summary reads those files. Today the `tty` format is monochrome. Its only
terminal-specific feature is hyperlinks, which it adds only when stdout is a terminal. Table
column widths count code points, so a title with an emoji or CJK characters pushes the
right-hand border out of line (`Table`'s own comment calls this a known limitation; roadmap
item 13 lists "wide characters").

## User Scenarios & Testing *(mandatory)*

### User Story 1 - See what needs attention at a glance (Priority: P1)

The maintainer runs `morning` (or a single section) in a terminal and can tell good, bad and
"needs attention" rows apart by colour without reading every cell: failing CI and merge
conflicts stand out, passing and approved items are visibly calm, and placeholders such as
"—", "none" or "not analysed" fade into the background.

**Why this priority**: This is the whole point of the feature. Scanning a 7-column table of
30 PRs, or a long CI table, is slow when every cell looks the same.

**Independent Test**: Render each section's `tty` output from the existing fixtures with
colour on, and check that each value class (see Key Entities) gets its style and that the
text is unchanged once the styling is stripped.

**Acceptance Scenarios**:

1. **Given** a `my-prs` report with a PR whose CI fails and whose merge state is "conflict",
   **When** it is rendered to a terminal, **Then** those cells are shown in the "bad" style,
   and an approved PR's review cell in the "good" style.
2. **Given** a `ci-status` report with a new failure and a known issue, **When** it is rendered
   to a terminal, **Then** the new failure stands out from the known one.
3. **Given** cells showing "—", "none" or "not analysed (…)", **When** they are rendered to a
   terminal, **Then** they are shown in the "muted" style.
4. **Given** any section, **When** it is rendered to a terminal, **Then** section headings are
   emphasised, and table borders are not coloured.
5. **Given** coloured output, **When** the styling is removed, **Then** the text is identical
   to today's output for the same report, apart from the symbols of User Story 3.

---

### User Story 2 - Plain output wherever colour does not belong (Priority: P1)

Colour must never leak into places that read the output as text: pipes, files, agents,
`--format md`, `--format json`, the saved results, or terminals of users who set `NO_COLOR`.

**Why this priority**: Equal to US1. Escape codes in a pipe or a saved file corrupt the output
for every consumer, and the summary reads the saved results. Breaking these would be a
regression, not a missing feature.

**Independent Test**: Run each command with stdout redirected, with `NO_COLOR` set, and with
`--format md` and `--format json`, and check that the output contains no escape codes and is
byte-for-byte what it is today.

**Acceptance Scenarios**:

1. **Given** stdout is not a terminal, **When** any command runs (including with
   `--format tty`), **Then** the output contains no colour codes.
2. **Given** `NO_COLOR` is set to any non-empty value, **When** any command runs in a terminal,
   **Then** the output contains no colour codes.
3. **Given** `--format json` or `--format md`, **When** any command runs in a terminal,
   **Then** the output is unchanged from today.
4. **Given** any run, **When** it saves section results, **Then** the saved documents are
   unchanged from today.

---

### User Story 3 - Symbols for status (Priority: P2)

Status cells carry a short symbol in front of the word (for example a tick for "approved", a
cross for a failure), so status stays readable without colour, for example for a colour-blind
reader.

**Why this priority**: It helps, but US1 already delivers most of the value.

**Independent Test**: Render each section's `tty` output and check that each status class has
its symbol and that the table stays aligned.

**Acceptance Scenarios**:

1. **Given** a status cell, **When** it is rendered, **Then** it starts with its class's
   symbol, followed by the existing word.
2. **Given** symbols are shown, **When** the table is rendered at any width, **Then** every
   row's borders line up.
3. **Given** colour is off (`NO_COLOR`, stdout not a terminal, `TERM=dumb`) or the format is
   `md` or `json`, **When** any command runs, **Then** no symbols are shown.

Symbols are plain Unicode symbols, one column wide in most terminals (for example ✓ ✗ ● ○ ⚠),
not emojis. They appear only in `tty` format and only when colour is on (FR-004), so every
plain output stays exactly as it is today.

---

### User Story 4 - Wide characters keep tables aligned (Priority: P2)

A PR title, job name or LLM reason that contains emojis, CJK characters or combining marks
does not push a table's borders out of line.

**Why this priority**: It is a precondition for US3 if emojis are chosen, and it fixes the
"wide characters" part of roadmap item 13 for real titles today.

**Independent Test**: Render a table whose cells contain double-width and zero-width
characters at several widths and check that every line has the same display width.

**Acceptance Scenarios**:

1. **Given** a cell containing an emoji or a CJK character, **When** the table is rendered,
   **Then** every line of the table has the same display width.
2. **Given** a cell containing a combining accent, **When** the table is rendered, **Then** it
   does not count as an extra column.
3. **Given** a long cell with wide characters that must wrap, **When** it is wrapped, **Then**
   no wide character is split across lines and no line is wider than its column.

### Edge Cases

- A coloured cell that wraps over several lines: every line is coloured, and the colour ends
  before the cell's right border on each line.
- A cell that is both a link and coloured: the link still works, and neither the link nor the
  colour codes count towards the column width.
- `--format tty` with stdout redirected: no colour, as today with links.
- `NO_COLOR` set but empty: treated as not set (the NO_COLOR convention).
- `TERM=dumb`: no colour.
- An unknown or future value in a status column: shown in the default style, never an error.
- Light and dark terminal backgrounds: every style stays readable on both.
- Footer lines ("Verdicts (LLM):", "All green: …", "Cancelled: …", "Blocked on their authors:
  …"): styled like the matching table cells where they show the same kind of value.
- LLM output: still labelled as LLM output in text (constitution, Principle II); colour is never
  the only label.
- Warnings and errors on stderr: out of scope (see Assumptions).

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: In `tty` format, when colour is enabled (FR-004), the output MUST style values by
  class: "bad" (failing CI, conflicts, changes requested, new CI failures), "warn"
  (pending or unknown states, review required, needs owner), "good" (passing, approved,
  mergeable, all green), "muted" (placeholders, "not analysed", cancelled) and "heading"
  (section headings and table headers). The exact mapping per column is fixed in the plan.
- **FR-002**: Styling MUST NOT change the text. With the style codes removed, the output MUST
  equal the uncoloured output of the same table, with each status cell's symbol and a space
  added in front of its text.
- **FR-003**: Meaning MUST NOT depend on colour alone. Every styled value keeps its word, and
  LLM output keeps its text label.
- **FR-004**: Colour MUST be enabled only when all of these hold: the format is `tty`, stdout
  is a terminal, `NO_COLOR` is unset or empty, and `TERM` is not `dumb`.
- **FR-005**: `--format md`, `--format json` and the saved results MUST NOT change.
- **FR-006**: Colour and link codes MUST NOT count towards column widths, and every styled
  segment MUST be closed before the next border, so borders are never coloured and a style never
  runs into the next cell or line.
- **FR-007**: Table widths and wrapping MUST use each character's display width in a terminal
  (two columns for emojis and East Asian wide characters, zero for combining marks), in all
  formats that lay out columns.
- **FR-008**: Wrapping MUST NOT split a character, an emoji sequence, or a style or link code.
- **FR-009**: When colour is on, status cells MUST start with their class's symbol, a plain
  one-column Unicode symbol (not an emoji), followed by a space and the existing word. When colour
  is off, and in `md` and `json`, no symbols are shown.
- **FR-010**: Unknown values in a status column MUST render in the default style.
- **FR-011**: The JVM build and the native executable MUST produce byte-identical output for the
  same report and the same environment.
- **FR-012**: No new runtime dependency, unless the plan shows that no existing code or library
  already in use can compute display widths, and the new one meets Principle VI.

### Key Entities

- **Value class**: the meaning of a displayed value for scanning: bad, warn, good, muted,
  heading, or default. Each section's view assigns a class to each status value; the renderer
  maps a class to a style and a symbol.
- **Colour decision**: whether this run colours its output, derived from the format, whether
  stdout is a terminal, `NO_COLOR` and `TERM` (FR-004).

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: In a terminal, every value listed in contracts/tty-output.md gets its tone and,
  in status columns, its symbol, and unlisted values get none (checked by unit tests).
- **SC-002**: With stdout redirected, with `NO_COLOR` set, and in `md` and `json` formats, the
  output of every command is byte-for-byte equal to its output before this feature (checked by
  the existing launch tests, unchanged). This holds for output without wide or
  zero-width characters. Where those appear, US4 changes only the alignment of `--format tty`
  tables.
- **SC-003**: For tables containing emojis, CJK and combining characters, every rendered line
  has the same display width at widths 60, 92 and 120 (checked by tests).
- **SC-004**: With colour on, the output with style codes removed equals the uncoloured output
  of the same table with the symbols added as text, for every reference table in the tests
  (checked by tests).
- **SC-005**: `./mvnw verify -Dnative` passes, and the native and JVM outputs are identical in
  a terminal and outside one.
- **SC-006**: A live `morning all` in the maintainer's terminal (dark and light theme) is
  judged easier to scan by the maintainer; recorded in the close-out.

## Clarifications

### Session 2026-11-28

- Q: Which symbols? → A: Plain Unicode symbols (✓ ✗ ● ○ ⚠), one column wide; no emojis.
- Q: Where do symbols appear? → A: Only in `tty` format and only when colour is on; never with
  `NO_COLOR`, in pipes, or in `md`.

## Assumptions

- The default is automatic: no new option is added. `NO_COLOR` turns colour off; there is no
  way to force colour into a pipe. A `--color` option can be added later if real use needs it.
- Only the 16 basic terminal colours plus bold and dim are used, so the user's terminal theme
  decides the actual shades and both light and dark backgrounds stay readable.
- Warnings and errors written to stderr stay plain. They are short and rare.
- Colour is applied only by the `tty` renderer; the section views decide a value's class, not
  its style, so `md` and `json` are untouched.
- Display width follows the usual terminal convention (Unicode East Asian Width and emoji
  presentation). Terminals that disagree (some render certain emojis one column wide) may still
  misalign; this is accepted and documented.
- The remaining parts of roadmap item 13 (more than 50 PRs, narrow terminals) stay out of
  scope. The "wide characters" part is closed by this feature.
- No LLM use (Principle I): styling is a fixed mapping from values to classes.
