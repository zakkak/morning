# summary fixtures

Trimmed `--format json` documents in the shapes of `morning.my-prs/1`, `morning.ci-status/1` and
`morning.review-candidates/1`. The tests save them through `ResultStore` into a temp cache. The
clock is `2026-11-25T08:05:00Z`.

Expected items, in the default order:

| id | Category | Item | Reason |
|---|---|---|---|
| i1 | changes-requested | quarkusio/quarkus#58610 | changes requested |
| i2 | my-ci-failures | oracle/graal#14954 | failing: lint, unit (e2e is unrelated, left out) |
| i3 | new-ci-failures | Nightly / default: Q IT Native (+1) | new |
| i4 | new-ci-failures | Nightly / default: Q IT Main | different failure |
| i5 | needs-owner | oracle/graal#12345 (tracked twice, listed once) | needs an owner; tracked for Q IT Main |
| i6–i10 | reviews | the top 5 of 7 candidates by score | the Why facts; "and 2 more" |

Not listed: graalvm/mandrel#901 (OTHER), the SEEN_BEFORE failure, the FIX_IN_PROGRESS issue, the
blocked review 58198.
