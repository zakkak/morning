# Data model: Colours and symbols in terminal output

All types are in `net.zakkak.morning.render`. None is saved or serialised: `results/` and
`--format json` are unchanged (FR-005), and no native registration root is added (R7).

## Tone (enum)

The spec's "value class" (research R4).

| Value | Style | Symbol |
|---|---|---|
| `DEFAULT` | none | none |
| `GOOD` | green | `✓` |
| `WARN` | yellow | `●` |
| `BAD` | red | `✗` |
| `MUTED` | dim | none |
| `HEADING` | bold | none |

- `style()` returns the SGR prefix (empty for `DEFAULT`); every styled segment ends with the
  reset `ESC[0m`.
- `symbol()` returns the symbol or null.

## Cell (record, extended)

Today: `Cell(String text, String url, List<String> lineUrls)`.

New components, defaulted so every existing call site keeps compiling and behaving the same:

| Component | Type | Meaning |
|---|---|---|
| `tone` | `Tone` | The whole cell's tone. Default `DEFAULT`. |
| `lineTones` | `List<Tone>` | One tone per `\n`-separated line; used instead of `tone` when not empty (mirrors `lineUrls`). |
| `status` | `boolean` | A status cell: with colour on, each non-empty line gets its tone's symbol and a space in front. |

Validation: `Cell.lines` checks that it gets one tone per line, as it does for `lineUrls`;
a line past the end of `lineTones` is `DEFAULT` (as `urlOf` returns null); a null tone is
`DEFAULT`. New factories: `Cell.of(text, tone)`,
`Cell.status(text, tone)`, and a `Cell.lines` variant with tones.

## Line (record, new)

`Line(String text, Tone tone)`: one footer line. Views return `List<Line>` from `footer(…)`;
`MarkdownRenderer` prints `text()`, `TtyRenderer` styles it when colour is on.

## Colour decision

`TerminalInfo.colour()` → `boolean`, and a testable overload
`colour(boolean terminal, Function<String,String> env)`:

`terminal && (env("NO_COLOR") is null or empty) && !"dumb".equals(env("TERM"))`.

`SectionRunner` calls it only for `--format tty`, and passes the result to `TtyRenderer.render(…,
colour)`, which passes it to `Table.renderBox(width, links, colour)`.

## DisplayWidth (final class, new)

- `int of(CharSequence)`: terminal columns of the text (research R5).
- Splitting helper for `Table.wrap`: the longest prefix, ending on a cluster boundary, whose
  width fits.

`Table.length` becomes `DisplayWidth.of`; nothing else measures text.

## Rendering order (per table line)

1. Wrap plain text with `DisplayWidth` (symbols included in the text when colour is on, so the
   widths account for them).
2. Pad to the column width.
3. Wrap the visible text in its OSC-8 link (if any), then in its style (if colour is on).
4. Write the border.

So codes never count towards widths, a style always ends before the border, and every wrapped
line of a multi-line cell carries its own style (spec edge cases).
