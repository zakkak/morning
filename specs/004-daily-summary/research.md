# Research: 004-daily-summary

Phase 0 of `plan.md`. Checked on 2026-11-25 against the code on `main` (002 and 003 merged) and
the Claude Code transcripts of the original `morning` skill.

## R1. SC-002 baseline (measured)

| `/morning` run | Model | Input (cache reads included) | Output | Total |
|---|---|---|---|---|
| 2026-11-10 | Claude Fable 5.1 | 3,488,701 | 86,249 | 3.57M |
| 2026-11-13 | Claude Fable 5.1 | 4,301,779 | 80,847 | 4.38M |
| 2026-11-16 | Claude Opus 5.5 | 6,058,713 | 43,580 | 6.10M |
| 2026-11-25 | Claude Opus 5.5 | 1,716,321 | 25,058 | **1.74M (baseline)** |

- Measured from the `/morning` invocation to the maintainer's next prompt: the main session plus
  every subagent that started in that window. Each message is counted once, by its message ID.
- **Decision (approved 2026-11-25):** the baseline is the latest run, 1.74M. SC-002 holds when a
  typical `morning all` uses at most about 348k tokens. A warm day is about 1 call of a few
  thousand tokens (R5). Even a cold day (15 root causes at about 10k each) stays well under.

## R2. Saved results: the existing JSON documents, one file per section

- **Decision:** every command saves, after each section, the same JSON document that
  `--format json` prints (`morning.my-prs/1`, `morning.ci-status/1`,
  `morning.review-candidates/1`), whatever `--format` is. It goes in
  `$cache/results/{key}.json`, where `key` is the first 32 hex characters of the SHA-256 of the
  section name. That is safe for any name, and stable.
- The file holds `{ section, type, savedAt, document, lastError }`.
  - On success, `document` is replaced and `lastError` cleared.
  - On a section failure (GitHub error), the last good `document` is kept and
    `lastError = { at, message }` is set (spec scenario 2).
- **A store of its own** (`summary.ResultStore`, like `StateStore`), not `CacheStore`:
  `--refresh` makes `CacheStore.get` return nothing, and the summary must still see the results.
  Pruning after 30 days still applies, so a section not run for 30 days has no saved result.
- **Why the JSON documents:** they are contracts already (additive only), tested, and free of
  logs and excerpts. The summary reads them as Jackson trees. A record round-trip would couple
  `summary` to every feature's internals.
- **Alternatives:** `runs/{date}.json`, one file per `all` run, as `docs/architecture.md` sketched.
  Rejected: commands other than `all` save too (clarified), and only the latest result per
  section matters.

## R3. Rule-based items per category

Each item has a category, a ref and link, a title, and a one-line reason taken from the saved
document. Items keep their source's order within a category.

| Category | Source | Selection | Reason text |
|---|---|---|---|
| `changes-requested` | my-prs | group `CHANGES_REQUESTED` | `changes requested` |
| `my-ci-failures` | my-prs | group `CI_FAILURE` | the failing checks not classified as unrelated, at most 3 names |
| `new-ci-failures` | ci-status | failures with novelty `NEW`, then `SEEN_BEFORE_DIFFERENT` | `<workflow> / <branch>: <job>` plus the novelty |
| `needs-owner` | ci-status | known issues with status `NEEDS_OWNER`, deduplicated by ref | `needs an owner` plus the failing job it is tracked for |
| `reviews` | review-candidates | the top 5 candidates by score, per section | the Why facts (003 R10) |

- **Order:** the `summary` section's `order`. Categories it omits follow, in the default order
  (spec scenario 3).
- **Five reviews per section:** a fixed constant, like 001's peer thresholds (roadmap item 12).
  More appear as "and N more in <section>".
- Blocked reviews (003 R10) are not to-dos and are left out.

## R4. When the summary runs

- **`morning summary`** reads the saved results of every configured non-summary section. It
  prints each section's age, and makes no GitHub request (FR-002).
- **`morning all` / `morning`** runs the sections and saves each result, then runs the same
  summary from the saved results. There is one code path, so `all` and `summary` can't disagree.
- **No configured `summary` section:** `all` prints no summary and `summary` exits 2 with
  `no summary section configured`, as the other commands do for their types. A `summary`
  section's position in the config doesn't matter: it always comes last, because it reads the
  others.
- **`--section`** narrows which sections run. The summary still covers every configured section,
  from saved results.
- **Ages:** a "From:" line lists each source with its time, for example `Mandrel CI 08:03`, and
  marks entries older than 24 hours as `(N days old)`. A section with `lastError` says
  `Mandrel CI failed at 08:10 (<message>); showing 11-24 08:05`. A section never run says
  `no results yet`.

## R5. US2: one `deep` call for the prioritised list

- **Input** (`SummaryInput`, FR-003): the rule items only: an `id` (`i1`, `i2`, …), category,
  ref, title, state and reason. No logs, excerpts or bodies. Titles are redacted and declared
  untrusted. About 30 items at about 60 tokens each comes to about 2k tokens (the spec allows
  about 3k).
- **Output** (`SummaryVerdict`): `items: [{ id, why }]`, in priority order. The ref, title and
  link are rendered from our own items: the LLM can't invent a link (Principle II). Unknown ids
  are dropped with a warning. Items the LLM left out are listed after the ranked ones, under
  "Not ranked by the LLM". `why` is at most 120 characters.
- **Model:** `deep` (the spec). It thinks by default, so `max-tokens` goes from 2048 to 4096.
  That leaves room for thinking and about 30 lines (003 R12). Root causes keep working with the
  extra headroom. `ReviewHint`'s lesson applies: no enums in the output record.
- **Confidence:** a priority order is not a judgement about facts, so it has no confidence. It is
  labelled as LLM output, per constitution 1.0.2: the column is `Why (LLM)`, and JSON has
  `"source": "llm"`.
- **Cache:** `llm/summary/{sha256(prompt version, model, input)}`. The same results on the same
  day cost no call.
- **Budget and errors:** the summary call comes last, from what is left of `--max-llm-calls`.
  Over budget, or after an earlier LLM error, it prints the rule list with a note. Its own
  failure is reported once (FR-006c), the rule list is printed, and the exit code is 1.
- **`--no-llm`, `llm.enabled: false`, or budget 0:** only the rule list (Principle V).
  `LlmKeyCheck.needed` also becomes true for a summary that would call the LLM.

## R6. FR-004: the run's LLM total

- At the end of `all` (and `summary`), one line: `LLM total: N calls (M cached); X input / Y
  output tokens`. It sums root causes, hints and the summary, and is printed even when it is 0.
  JSON gets `llm` on the summary document, plus a `runTotal`.

## R7. SC-001 (5 calls or fewer when warm)

- Warm means the root-cause verdicts and hints are cached, and the summary input differs from
  yesterday's. That is 1 summary call, plus any new CI signature, plus `--explain` hints for
  changed PRs (off by default). `SummaryCommandTest` checks a warm second `all`: 0 calls, the
  summary cached too. `AllCommandTest` checks a cold run: the root causes plus 1.

## R8. Live run (2026-11-25, read-only, the maintainer's token)

| Run | Exit | Time | GitHub requests | Items |
|---|---|---|---|---|
| `morning --no-llm` (all three sections, then the summary) | 0 | 59 s | as in 001–003 | 10: 1 changes requested, 4 my CI failures, 5 reviews |
| `morning summary --no-llm` | 0 | 1 s | 0 | the same 10, from the saved results |

- Mandrel CI had no failed jobs in the window, so there are no new-ci-failures or needs-owner
  items. The review section had exactly 5 candidates, so no "and N more" row.
- `results/` holds one file per section (3), each with its `--format json` document.
- The run moved Mandrel CI's saved window start (`state.json`), as any `morning ci` does.
- Observation for tuning, not a defect: my-ci-failures reasons can be long, for example #456 with
  10 failing matrix jobs. The 3-name cap plus `(+7)` keeps them to one line.

## R9. Live LLM run (2026-11-25, the maintainer's key)

| `morning` run | LLM calls | Cached | Input / output tokens | Total |
|---|---|---|---|---|
| First | 1 (the summary) | 0 | 1,821 / 355 | 2,176 |
| Second, a minute later | 0 | 1 | 0 / 0 | 0 |

- **SC-001** (5 calls or fewer when warm): 0 calls on the warm run. Mandrel CI had no new
  failures, so there were no root causes to analyse.
- **SC-002** (at most about 348k tokens; baseline 1.74M): 2,176 tokens on the first run, which is
  about 99.9% fewer than the original skill's latest run.
- **Ranking:** 9 of 10 items were ranked: the review request first, then the changes request on my
  ADR, then the four CI failures on my PRs, then reviews. The stalled #45812 was left out and
  listed under "Not ranked by the LLM". The reasons stayed within the input facts, and all titles
  and links came from the rule items.
