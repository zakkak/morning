# Contract: coloured `tty` output

Applies only when colour is on (`--format tty`, stdout a terminal, `NO_COLOR` unset or empty,
`TERM` not `dumb`). Otherwise every output is exactly as before this feature. Tones and symbols:
[data-model.md](../data-model.md). "Status" marks columns that get a symbol.

Values not listed (including future enum values) are `DEFAULT` (FR-010).

## All sections

| Element | Tone |
|---|---|
| Section heading line | HEADING |
| Table header row | HEADING |
| Table borders | none, ever |
| `note: …` footer lines | WARN |
| `LLM: … calls …` footer line | MUTED |

## my-prs

| Column | Status | Values → tone |
|---|---|---|
| Review | yes | `approved` GOOD; `changes requested` BAD; `review required` WARN; `—` MUTED |
| CI | yes | any `failing` BAD; else any `pending` WARN; `passing` GOOD; only `cancelled`, or `none`, MUTED |
| Failing checks | no | per line: a `related` verdict BAD; `unsure` WARN; `not analysed…` MUTED; rule classes and `not related` DEFAULT |
| Merge | yes | `ok` GOOD; `conflict` BAD; `?` WARN |
| Action | no | only `ready to merge` GOOD; only `draft` MUTED; else DEFAULT |

"No open PRs": GOOD. `Verdicts (LLM):` and its entries: DEFAULT (they keep their text label).

## ci-status

| Column | Status | Values → tone |
|---|---|---|
| New? | yes | `new` BAD; `seen before, different failure` WARN; `seen before` MUTED |
| Tracked/known issues | no | `none` MUTED |
| Known issue status | yes | per line: `Needs owner` BAD; `Being worked on`, `Fix in progress`, `PR open` WARN; `Fixed`, `PR merged` GOOD; `Closed (not planned)`, `PR closed` MUTED |
| Root cause | no | `not analysed…`, `log unavailable` MUTED; analysed text DEFAULT |

"No failed jobs since …": GOOD. Footer `All green: …` GOOD; `Cancelled: …` MUTED.

## review-candidates

| Column | Status | Values → tone |
|---|---|---|
| Size | no | `too big (…)` WARN |
| Why | no | the LLM hint line MUTED (still labelled in text) |
| Matches | no | `—` MUTED |

"No PRs match the section's interests.": MUTED.

## summary

| Column | Status | Values → tone |
|---|---|---|
| Category | yes | `changes requested`, `my CI failure`, `new CI failure` BAD; `needs owner` WARN; `review` DEFAULT |
| Item / Reason / Why (LLM) | no | DEFAULT; the `and N more in …` row MUTED |

"Nothing to do.": GOOD. Footer `LLM ranking: not analysed…` and the run-total line: MUTED.

## Status cell layout

With colour on, a status cell line reads `<symbol> <word>`, for example `✓ approved`,
`✗ conflict`, `● review required`. The symbol and the space count towards the column width.
MUTED and DEFAULT lines get no symbol.
