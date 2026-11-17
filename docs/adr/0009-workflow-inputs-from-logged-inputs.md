# 0009. `workflow-inputs` tracking reads logged inputs, with a repository per key

- Status: accepted
- Date: 2026-11-16
- Supersedes: the `workflow-inputs` strategy description in 0008

## Context

ADR-0008 described `workflow-inputs` as "issue numbers are read from configured keys in the
workflow YAML". Planning feature 002 checked graalvm/mandrel's real convention
(`specs/002-ci-status/research.md`, R4). It found three things that description does not
cover:

- **The updater never reads the YAML.** `.github/quarkus-ecosystem-issue.java` reads the
  numbers from **logged** inputs: lines like `  issue-number: 898`, printed by the job
  "Resolve Version and Generate Matrix". Repo Sync instead echoes its number in its own
  job.
- **The two keys point at different repositories.** `issue-number` refers to
  graalvm/mandrel (or the logged `issue-repo`), but `mandrel-it-issue-number` refers to
  `Karm/mandrel-integration-tests`, which the updater hardcodes.
- **Each key covers only some jobs.** Which jobs go to which issue is decided by
  substrings of the job name (`Q IT`, `Mandrel build`, … versus `Q Mandrel IT`), under
  the job's configuration prefix (the first `" / "` segment).

## Decision

- `workflow-inputs` reads logged inputs:
  1. Find the job under the failed job's prefix whose name contains `tracking.inputs-job`,
     and read its log.
  2. If there is no such job, or its log lacks the keys, read the failed job's own log.
  3. Match `<key>: <value>`.
- `tracking.issue-keys: [..]` is replaced by `tracking.issues`, a list of
  `{key, repo | repo-key, jobs}`:
  - `repo` names the issue repository explicitly;
  - `repo-key` names a logged input that holds it;
  - with neither, the section's `repo` is used;
  - `jobs` gives job-name substrings, and defaults to every failed job under the prefix.
- The job prefix and the excerpt logic are ported from the updater. Nothing Mandrel-specific
  goes in `src/main`; `examples/zakkak.yaml` carries Mandrel's values.

## Alternatives considered

- **Workflow YAML at `head_sha`.** It handles `with:` keys, but not echoed keys or the
  hardcoded IT repository, and it needs reusable-workflow and expression resolution.
- **Keep `issue-keys` and add an `issue-repos` map.** It cannot express which jobs belong to
  which issue, so IT failures would be attributed to both issues.

## Consequences

- This is a breaking change to the configuration. The project has no releases yet, and the
  only known config is `examples/zakkak.yaml`, which is updated. The old key is rejected
  with a hint.
- Logs of inputs jobs are small. They are fetched only for prefixes that have failures, and
  are cached.
