# Contract: CLI (003 additions)

This extends `specs/001-my-prs/contracts/cli.md` and `specs/002-ci-status/contracts/cli.md`.

```
COMMAND
  reviews    run the review-candidates section(s)
  all        every configured section, in config order: my-prs, ci-status and
             review-candidates run; summary prints "not supported yet"

GLOBAL OPTIONS (new)
  --explain               reviews only: a one-line LLM summary of what each of a section's
                          top explain-top PRs does, with its priority. Ignored by other commands.
```

The LLM key is needed only with `--explain` (and not `--no-llm`). `morning reviews` alone makes
no LLM call.

## Output (tty and md)

One block per section (values illustrative):

```
Quarkus native-image reviews: quarkusio/quarkus, 11 of 366 open PRs
| PR | Title | Why | Size | CI | Approvals | Score |
|---|---|---|---|---|---|---|
| #45176 | ThrowMissingRegistrationErrors: AWT … | review requested<br>**/*Substitution*.java | +12 −3, 1 file | none | — | 6.0 |
| #58420 | Remove three Netty and Vert.x native-image … | re-review<br>**/graal/** | +40 −210, 6 files | green | changes requested | 7.0 |
| #34100 | … | label: area/native-image | too big (303 files) | failing | 1 approval | 1.0 |

Hidden: 1 PR whose latest commit you already reviewed
```

- **PR** links to the PR. **Why** lists the reasons, one per line (data-model, reasons order).
- **Size:** `+<additions> −<deletions>, <n> file(s)`, or `too big (<n> files)`.
- **CI:** `green`, `failing`, `pending`, `none`.
- **Approvals:** `<n> approval(s)` (by others), `changes requested`, or `—`, from
  `reviewDecision` and the approval count.
- **Score:** one decimal. `--format json` has the per-weight terms.
- With `--explain`, a **Summary** column comes after Score. Rows below `explain-top` show `—`.
  The other cells have two lines:
  - `LLM: <what the PR does>`, or `not analysed`, `not analysed (budget)` or
    `not analysed (LLM error)`;
  - `Priority: <reasons>`, from the score terms, highest first: `review requested`,
    `re-review`, `CI green`, `approved, needs more reviews`, `small`, `mergeable`,
    `open <n> days`, `on hold`. Computed, never written by the LLM. `Priority: none` when no
    term applies.
- **Footer lines, each only when non-empty:** hidden count; warnings (for example "more than
  1,000 open PRs: only the oldest 1,000 were scanned"); the LLM usage line (only with
  `--explain` and the LLM in use).
- **No candidates:** the table is replaced by `No PRs match the section's interests.`

## Exit codes

These are unchanged. A section that fails (for example the token can't read the repository)
reports `morning: section "<name>": <message>`. The others still run, and the exit code is 1.
An LLM error is reported once, the table is still printed, and the exit code is 1.
