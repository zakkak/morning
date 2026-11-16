# Contract: `ci-status` configuration

This extends `specs/001-my-prs/contracts/config.md`. `tracking.issue-keys` is replaced (research
R4, ADR-0009); `examples/zakkak.yaml` is updated to match.

```yaml
morning:
  sections:
    - type: ci-status
      name: Mandrel CI                  # optional; default "ci-status <repo>"
      repo: graalvm/mandrel             # required
      branches: ["default", "mandrel/*"]  # optional globs; default: all
      workflows: ["Nightly*", ".github/workflows/weekly.yml"]  # optional; name or path globs
      events: [schedule, workflow_dispatch]   # optional globs; default: all
      include-fork-prs: false           # default false
      tracking:                         # optional; default strategy none
        strategy: workflow-inputs       # none | workflow-inputs
        inputs-job: "Resolve Version and Generate Matrix"   # optional
        issues:
          - key: issue-number
            repo-key: issue-repo        # repo read from this logged input
            jobs: ["Q IT", "Mandrel build", "Quarkus build", "Get test matrix"]
          - key: mandrel-it-issue-number
            repo: Karm/mandrel-integration-tests
            jobs: ["Q Mandrel IT"]
      related-repos: [oracle/graal, Karm/mandrel-integration-tests]
  llm:
    enabled: true
    max-calls: 15
```

## Validation (exit code 2, before any API call)

| Path | Rule | Message |
|---|---|---|
| `…repo`, `…related-repos[i]`, `…issues[i].repo` | `owner/name` | `must be owner/name` |
| `…tracking.strategy` | `none` or `workflow-inputs` | Jackson enum error |
| `…tracking.issues` | non-empty when `workflow-inputs`; absent when `none` | `required for strategy workflow-inputs` / `not allowed for strategy none` |
| `…issues[i].key` | required, `[A-Za-z0-9_-]+` | `must be an input name` |
| `…issues[i]` | at most one of `repo`, `repo-key` | `repo and repo-key are mutually exclusive` |
| `…tracking.issue-keys` | removed | unknown-property error, hinting at `issues` |
| `llm.max-calls` | ≥ 0 | (unchanged) |

Unknown keys are rejected everywhere, as in 001. Secret-looking values are rejected, as in 001.
