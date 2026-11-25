# Contract: CLI (003 additions)

This extends `specs/001-my-prs/contracts/cli.md` and `specs/002-ci-status/contracts/cli.md`.

```
COMMAND
  reviews    run the review-candidates section(s)
  all        every configured section, in config order: my-prs, ci-status and
             review-candidates run; summary prints "not supported yet"

GLOBAL OPTIONS (new)
  --explain               reviews only: one short LLM clause, with its confidence, under the Why
                          facts of a section's top explain-top PRs. Ignored by other commands.
```

The LLM key is needed only with `--explain` (and not `--no-llm`). `morning reviews` alone makes
no LLM call.

## Output (tty and md)

One block per section (values illustrative):

```
Quarkus native-image reviews: quarkusio/quarkus, 9 of 340 open PRs
| PR | Title | Size | Why | Matches | Score |
|---|---|---|---|---|---|
| #58515 | Stop initializing the Netty … | +0 −4, 1 file | Review requested from you, CI green, no other reviews | — | 8.3 |
| #58678 | Recompute the jctools long array shift … | +2 −2, 1 file | CI failing, no other reviews<br>LLM (medium): the red Kubernetes job looks unrelated | **/graal/** | 2.1 |

Blocked on their authors: #58198 (you requested changes), #58418 (you approved)
```

- **PR** links to the PR.
- **Size:** `+<additions> −<deletions>, <n> file(s)`, or `too big (<n> files)`.
- **Why** (research R10), written by code, comma-separated, in this order when they apply:
  `review requested from you`; `you requested changes; the author pushed on MM-DD` or
  `you approved; new commits on MM-DD`; `CI green`, `CI failing`, `CI running` or `no CI`;
  `no other reviews`, or `approved by <logins>` and `changes requested by <logins>`;
  `merge conflicts`; `on hold (<label>)`; `stalled since MM-DD` (30 days without an update).
  Dates in another year are `yyyy-MM-dd`.
  With `--explain`, the top `explain-top` rows get a second line: `LLM (<confidence>): <clause>`,
  nothing when the LLM had nothing to add, or `LLM: not analysed`, `LLM: not analysed (budget)`,
  `LLM: not analysed (LLM error)`, `LLM: not analysed (unreadable answer)`.
- **Matches:** the labels, glob and keywords that matched, one per line; `—` for a PR listed only
  because my review is requested.
- **Score:** one decimal. `--format json` has the per-weight terms.
- **Footer lines, each only when non-empty:** `Blocked on their authors: #N (<reason>), …`, with
  links; warnings (for example "more than 1,000 open PRs: only the oldest 1,000 were scanned");
  the LLM usage line (only with `--explain` and the LLM in use).
- **No candidates:** the table is replaced by `No PRs match the section's interests.`

## Exit codes

These are unchanged. A section that fails (for example the token can't read the repository)
reports `morning: section "<name>": <message>`. The others still run, and the exit code is 1.
An LLM error is reported once, the table is still printed, and the exit code is 1.
