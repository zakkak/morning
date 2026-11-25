# Contract: CLI (004 additions)

```
COMMAND
  summary    the prioritised to-do list from the latest saved results; no GitHub request
  all        every configured section in config order, then the summary (when configured)
  (none)     same as all
```

The other commands also save their sections' results now (research R2). Their output is unchanged.

## Output (tty and md)

```
Summary: from My PRs 08:02, Mandrel CI 08:03, Quarkus native-image reviews 07:40
| # | Item | Why (LLM) |
|---|---|---|
| 1 | quarkusio/quarkus#58610 Fix the native build of … | Changes requested two days ago; small fix unblocks the release |
| 2 | Mandrel CI: Nightly / default: Q IT Main (new) | New failure since the last run; nobody owns it yet |
| … |
Not ranked by the LLM: graalvm/mandrel#898 (needs an owner)
LLM: 1 call, 0 cached, 0 skipped; 2,140 input / 410 output tokens
LLM total: 3 calls (2 cached); 14,900 input / 1,020 output tokens
```

- Without the LLM, or when its list is unavailable, the table is the rule list, with a Category
  column and a Reason column instead of `Why (LLM)`, in `order` (research R3):
  `| # | Category | Item | Reason |`.
- **Item** links to the PR, run or issue. With the LLM, the title and link come from the rule
  item, never from the LLM.
- **From:** each source with its time; `(N days old)` past 24 hours; `failed at HH:MM (<message>);
  showing <date time>`; `no results yet`.
- More than 5 review candidates: `and N more in <section>` after the last review row of the rule table. In the LLM-ranked view, `More reviews: N in <section>` in the footer.
- **No items:** `Nothing to do.` The "From:" line is still printed.
- `LLM total` is printed at the end of `all` and `summary` (FR-004).

## Exit codes

These are unchanged. `summary` with no summary section configured gives exit 2. A summary LLM
error is reported once, the rule list is printed, and the exit code is 1.
