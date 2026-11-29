# Research: Colours and symbols in terminal output

Findings for [plan.md](plan.md), checked on 2026-11-29 against the code on `main` (`abc644e`
plus the spec commits) and JDK 25.0.5.

## R1. Where `tty` output is produced today

- `SectionRunner` picks the format (`--format`, else `tty` when `TerminalInfo.stdoutIsTerminal()`,
  else `md`) and calls `TtyRenderer.render(report, width, links)` with
  `links = TerminalInfo.stdoutIsTerminal()`, so `--format tty` into a pipe already drops links.
- `TtyRenderer` prints the view's heading, then `Table.renderBox(width, links)` or an "empty"
  sentence, then the view's footer lines. `MarkdownRenderer` uses the same views.
- The four views (`MyPrsView`, `CiStatusView`, `ReviewCandidatesView`, `SummaryView`) build
  `Cell`s from text; `Cell` already carries a per-cell link and per-line links (`lineUrls`), and
  `Table` adds OSC-8 codes only after wrapping, so they never count towards widths.

**Decision:** colour follows the same path as links: views state *what* a value means (a tone,
R4), `Table` and `TtyRenderer` decide *how* to show it, after wrapping. `md` and `json` never see
tones. **Rationale:** the link mechanism already proves that codes added after layout keep widths
and wrapping right (FR-006, FR-008), and it keeps `md` and `json` untouched (FR-005).

## R2. The colour decision (FR-004)

`colour = format == tty && stdoutIsTerminal() && isEmpty(getenv("NO_COLOR")) && !"dumb".equals(getenv("TERM"))`.

- `TerminalInfo` already owns terminal checks and takes the environment as a function for
  tests (`width(option, env, stty)`); the decision goes there in the same style.
- `System.getenv(name)` is allowed by the ArchUnit rule (only the no-argument `getenv()` is
  confined to `LlmKeyCheck`).
- NO_COLOR convention (no-color.org): set *and non-empty* disables colour.

**Alternatives:** picocli's `Help.Ansi.AUTO` (already on the classpath, 4.7.7) has its own
detection, which need not match the `isTerminal()` check used for links; one decision for both
is simpler to reason about. A `--color` option: rejected by the spec's assumptions.

## R3. Escape codes

SGR codes only: bold `ESC[1m`, dim `ESC[2m`, red `ESC[31m`, green `ESC[32m`, yellow `ESC[33m`,
and reset `ESC[0m` after every styled segment. The 16 basic colours follow the user's theme, so
light and dark backgrounds both work (spec Assumptions).

**Decision:** five constants in `render`, no library. **Alternatives:** picocli's
`Help.Ansi.Style` enum has the same codes, but would make `render` depend on picocli, and its
`@|style text|@` markup must never be applied to fetched text (a PR title containing `@|` would
be interpreted). Jansi or JLine: a new dependency for five constants (Principle VI).

## R4. Tones and symbols

A **tone** is the spec's "value class": `DEFAULT`, `GOOD`, `WARN`, `BAD`, `MUTED`, `HEADING`.

| Tone | Style | Symbol (status cells only) |
|---|---|---|
| GOOD | green | `✓` U+2713 |
| WARN | yellow | `●` U+25CF |
| BAD | red | `✗` U+2717 |
| MUTED | dim | none |
| HEADING | bold | none |
| DEFAULT | none | none |

- Symbols appear only in *status cells* (the columns listed in
  [contracts/tty-output.md](contracts/tty-output.md)) and only with colour on (clarification Q2).
- `✓` and `✗` are East Asian Width "Neutral" (one column everywhere). `●` is "Ambiguous": one
  column except in terminals set to treat ambiguous characters as wide (CJK locales). The table
  borders (`─ │ ┌`) are Ambiguous too, so this adds no new risk. `⚠` (U+26A0) was dropped: many
  terminals draw it as a wide emoji glyph although it is one column wide.
- The full value → tone mapping, per section and column, is in the contract.

## R5. Display width (FR-007, FR-008)

The JDK has no `wcwidth`, but has what is needed:

- grapheme clusters: `Pattern.compile("\\X")` (extended grapheme clusters; checked on 25.0.5:
  `👨‍👩‍👧`, `👍🏽`, `🇬🇷`, `e` + U+0301 and `⚠️` are each one cluster);
- `Character.isEmojiPresentation(int)` (JDK 21+): true for `✅ ❌ 👍 🇬`, false for `⚠ ✓ ✗ ●`.

**Decision:** an in-house `DisplayWidth` (about 40 lines). Per cluster:

- 0 when it has no visible base (only combining marks, format or control characters);
- 2 when any code point has emoji presentation, when it contains U+FE0F (emoji variation
  selector), or when its first code point is in the East Asian Wide/Fullwidth ranges (the
  standard short list: Hangul Jamo, CJK and its punctuation, Hiragana/Katakana, Hangul
  syllables, CJK compatibility, fullwidth forms, planes 2 and 3);
- 1 otherwise.

`Table` measures with it instead of `Character.codePointCount`, and splits over-long words at
cluster boundaries without exceeding the column (a wide character is never cut and never pushes
a line one column over).

**Alternatives:** JLine's `WCWidth` (001 research R9 already chose "no JLine"; a terminal
library for one function); ICU4J's `UCharacter` East Asian Width property (about 14 MB). Both
would also need Principle VI checks and native registration.

**Limits (documented):** terminals disagree for some emoji (text-default symbols with VS16,
newer emoji than the terminal's font); those may still misalign. Accepted in the spec.

## R6. Existing outputs stay byte-identical (SC-002)

- `md` and `json` do not lay out columns and never see tones: unchanged.
- `tty` with colour off: tones are ignored, no symbols, widths computed with `DisplayWidth`.
  For text without wide or zero-width characters, `DisplayWidth` equals the code-point count,
  so output is unchanged. The fixtures' non-ASCII characters are `—` U+2014 and `−` U+2212
  (both one column) and the box characters: launch tests' expected output stays as is.
- A real title with an emoji or CJK text now lines up in `--format tty`: an intended change
  (US4), closing the "wide characters" part of ROADMAP item 13.

## R7. Native executable (FR-011)

`Pattern`, `Character` and string building need no reflection or resources; no new dependency
and no new JSON-bound type, so ADR-0011's roots are unchanged. `./mvnw verify -Dnative` runs the
launch tests natively (plain output); the render unit tests are JVM-only, as today. A
manual native run in a terminal (quickstart) covers the coloured path.

## R8. Footers and headings

Footer lines are `List<String>` built by the views and shared by `md`. To give a line a tone
without string matching in the renderer, views return `Line(text, tone)` records; `md` uses
`text()` only. Headings and the "empty" sentences are styled by `TtyRenderer` directly
(heading → HEADING; "No open PRs", "No failed jobs since …", "Nothing to do." → GOOD; "No PRs
match the section's interests." → MUTED).

## R9. Out of scope, noticed while reading

- **Control characters in fetched text.** PR titles, job names and LLM reasons go to the
  terminal as they are. A title containing an escape sequence is passed through, and its code
  points are counted as width. This predates the feature and is not changed by it (spec scope);
  `DisplayWidth` counts control characters as zero, so alignment is no worse. Worth a separate
  roadmap item: strip or replace C0/C1 controls in `tty` and `md` output.
- stderr warnings stay plain (spec Assumptions).

## R10. Live check (2026-11-29, T033)

Read-only, `--no-llm`, through `script` for a terminal, `COLUMNS=140`, on the reference config.

- `all` (JVM): ci-status, review-candidates and summary rendered with colour (bold headings and
  headers, `✗ new`, `✗ new CI failure`, muted `none` and `not analysed`, green "All green" line);
  every table line equally wide. `my-prs` failed both times (JVM and native) with GitHub HTTP 504 on
  `BaseAndAttempts`, after the built-in retries. No GraphQL document, GitHub class or dependency
  changed on this branch, so this is GitHub-side (see AGENTS.md, "GraphQL page timeouts").
- JVM against native, `reviews` back to back in a terminal: byte-identical (FR-011, SC-005).
- Plain output, counting `ESC` bytes (`ESC[` for the terminal cases): piped default 0, piped
  `--format tty` 0, `NO_COLOR=1` in a terminal 0, `TERM=dumb` 0; `NO_COLOR=` (empty) coloured.
- `./mvnw verify -Dnative -Dquarkus.native.container-build=true`: 70 native launch tests pass.
- SC-006 (readability, dark and light theme) is the maintainer's judgement; not yet recorded.
