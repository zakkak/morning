# Contract: CLI (001 scope)

```
morning [GLOBAL OPTIONS] [COMMAND]

COMMAND
  prs        run the my-prs section(s)
  all        every configured section, in config order; in 001 only my-prs sections
             run, and each other section prints "not supported yet" (see below)
  (none)     same as `all`

GLOBAL OPTIONS
  --config=<path>         default: $XDG_CONFIG_HOME/morning/config.yaml, else
                          ~/.config/morning/config.yaml
  --section=<name>        run only the named section(s); repeatable
  --format=tty|md|json    default: tty if stdout is a terminal, else md
  --width=<n>             default: $COLUMNS, then `stty size`, then 120
  --no-llm                accepted; no effect in 001 (no LLM use yet). From US2: skip the
                          relatedness verdicts; failing checks show the rule result only
  --max-llm-calls=<n>     run-wide LLM call budget (from 002); default llm.max-calls, else 30
                          (was 15; research R12)
  -h, --help / -V, --version
```

## Exit codes

| Code | Meaning |
|---|---|
| 0 | success; also when there are no open PRs |
| 1 | at least one section failed at run time (for example a GitHub API error); other sections still rendered |
| 2 | usage, configuration or credential error, reported before any API call |

## Streams

- stdout carries the report only.
- stderr carries diagnostics.
- No token or secret appears in either stream (tested).

## Error message formats (stderr)

```
morning: no configuration found at <path>. See examples/ in the morning repository, or pass --config.
morning: invalid configuration <path>: morning.sections[1].include-orgs: <message>
morning: GitHub token not found. Set GITHUB_TOKEN or GH_TOKEN, or log in with `gh auth login`.
morning: section "<name>": <type> is not supported yet (planned in feature <NNN>)
```

## US2 additions (plan of 2026-11-26)

- `prs` (and `all` with a `my-prs` section) needs the LLM key unless `--no-llm`,
  `llm.enabled: false` or a budget of 0 (research R18):

  ```
  morning: LLM API key not found. Set QUARKUS_LANGCHAIN4J_ANTHROPIC_API_KEY, or pass --no-llm.
  ```

- A provider error is reported once on stderr; the table is still printed and the exit code is 1:

  ```
  morning: LLM API key rejected (HTTP 401). Check QUARKUS_LANGCHAIN4J_ANTHROPIC_API_KEY, or pass --no-llm.
  morning: LLM request failed (<detail>); remaining relatedness verdicts not analysed.
  ```

- tty and md output end the my-prs section with the verdict list and the LLM line:

  ```
  Verdicts (LLM):
  [1] graalvm/mandrel#912, 2 checks: related (high). <reason>
  note: 3 failures not analysed (budget 30)
  LLM: 2 calls, 1 cached, 3 skipped; 9,812 input / 312 output tokens   # CiStatusView.llmLine, reused
  ```

  The "Failing checks" cell shows, per verdict, `<verdict> (<confidence>) [n]: <check names>`;
  checks without one show `not analysed`, `not analysed (budget)`, `not analysed (no log)`,
  `not analysed (unreadable answer)` or `not analysed (LLM error)`.
