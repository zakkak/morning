# Contract: CLI (002 additions)

This extends `specs/001-my-prs/contracts/cli.md`; everything there still holds.

```
COMMAND
  ci         run the ci-status section(s)
  all        every configured section, in config order: my-prs and ci-status run;
             review-candidates and summary print "not supported yet"

GLOBAL OPTIONS (new)
  --since=<time>          ci only: window start. ISO-8601 instant (2026-11-15T08:00:00Z),
                          date (2026-11-15, i.e. midnight UTC), or relative (24h, 3d).
                          Default: the section's last successful run, else 24h ago.
                          Neither reads nor updates the saved state.
  --refresh               ignore cached excerpts, inputs, signatures and verdicts
                          (the cache is still written)
  --max-llm-calls=<n>     LLM call budget for the whole run; overrides llm.max-calls
  --no-llm                now effective: no LLM calls; root cause shows "not analysed"
```

## Output (tty and md)

One block per `ci-status` section:

```
Mandrel CI: graalvm/mandrel, runs since 2026-11-15 08:02 UTC
| Workflow / branch / run | Event | Job | New? | Tracked/known issues | Known issue status | Root cause |
|---|---|---|---|---|---|---|
| Nightly / default / #1412 | schedule | Q main G 25 latest / Q IT Main | seen before | graalvm/mandrel#898<br>quarkusio/quarkus#58136 | <br>Fix in progress | (medium) Quarkus … matches quarkusio/quarkus#58136 |

(The tty format draws the same table with box characters, wrapped to `--width`.)

All green: Repo Sync (default), Issue Updater (default), Mark stale (default)
Cancelled: Bi-weekly (default), 4 jobs cancelled
LLM: 2 calls, 1 cached, 0 skipped; 14,210 input / 512 output tokens
```

- **Run cell:** `<workflow> / <branch> / #<run number>`, linked to the run. **Job** is linked to
  the job, and collapsed siblings are listed one per line.
- **New?:** `new`, `seen before`, or `seen before, different failure`.
- **Tracked/known issues:** the tracking issue on the first line, then one known issue per line,
  all linked; `none` if there is none.
- **Known issue status:** one line per known issue, aligned with the issues column: `Fixed`,
  `Fix in progress`, `Being worked on`, `Needs owner`, `Closed (not planned)`; `PR open`,
  `PR merged` or `PR closed` for referenced PRs.
- **Root cause:**
  - `(<confidence>) <root cause>`, plus `matches <ref>` when one matched;
  - otherwise one of `not analysed`, `not analysed (budget)`, `not analysed (LLM error)`,
    `log unavailable`.
- **Footer lines, each only when non-empty:** the green groups; the cancelled groups;
  `<n> failures not analysed (budget <max>)`; warnings; the LLM usage line (absent with
  `--no-llm`).
- **No failing groups:** the table is replaced by `No failed jobs since <time>.`

## Exit codes

These are unchanged. A section whose repository the token cannot read reports
`morning: section "<name>": <message>` on stderr; the other sections still run, and the exit
code is 1.

With LLM analysis on, `ci-status` sections are printed after every one of them has been fetched, so that the budget order applies across sections (FR-006a). `my-prs` sections are printed as soon as they are ready.

The key is detected only as the `QUARKUS_LANGCHAIN4J_ANTHROPIC_API_KEY` environment variable, as the architecture specifies. A key passed any other way, for example as a `-D` system property, counts as missing.

A missing LLM key is a usage error (exit code 2, before any API call), but only when
the LLM would be used: a `ci-status` section is selected, `--no-llm` is absent,
`llm.enabled` is true, and the budget is greater than 0.

An LLM failure during the run is an error with exit code 1:

- the key was rejected;
- the provider could not be reached;
- any other provider failure.

After the first failure, no further LLM call is made; its message is printed once, and the
tables are still rendered. The rows that needed the LLM show `not analysed (LLM error)`.

## Messages (stderr)

```
morning: LLM API key not found. Set QUARKUS_LANGCHAIN4J_ANTHROPIC_API_KEY, or pass --no-llm.
morning: --since: cannot parse "<value>"; use an ISO-8601 time, a date, or 24h/3d
morning: LLM API key rejected (HTTP <401|403>). Check QUARKUS_LANGCHAIN4J_ANTHROPIC_API_KEY, or pass --no-llm.
morning: LLM provider unreachable (<cause, e.g. "connect timed out: api.anthropic.com">). Check the network, or pass --no-llm.
morning: LLM request failed (<status or cause>); remaining root causes not analysed.
morning: section "<name>": tracking issue <ref>: older comments not read (streak longer than 30 comments)
```
