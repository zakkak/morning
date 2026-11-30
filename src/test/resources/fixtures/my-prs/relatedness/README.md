# my-prs relatedness fixtures (spec 001 US2)

Hand-written in the recorded response shape. `example-org/alpha`:

- **#11** (older): `IT (ubuntu)` (job 501) and `IT (macos)` (502) fail with the same log, so one
  signature; `IT (windows)` (503) has an expired log (HTTP 410); `build` (504) passed.
- **#12**: `docs build` (601) fails with a download timeout.

`attempts-and-peers.json` is empty and there is no `base-history-*.json` (base: null), so no
rule classifies anything. The REST job and log
responses are inline in `PrsVerdictsTest`. `anthropic/` holds the model's answers: related/high
for #11, not related/high for #12, plus medium and unreadable variants.
