# 0010. Quarkus platform extensions follow the platform BOM

- Status: accepted
- Date: 2026-11-16
- Supersedes: the `quarkus-langchain4j` version in 0002

## Context

ADR-0002 chose `quarkus-langchain4j` 1.15.1, its latest stable release, which comes in
through the extension's own BOM (`io.quarkiverse.langchain4j:quarkus-langchain4j-bom`). The
Quarkus 3.40.1.2 platform also ships a member BOM, `io.quarkus.platform:quarkus-langchain4j-bom`,
which pins 1.13.4. Both build and run the AI service shapes that 002 needs (a named model,
a `Result<record>` return type, tools); this was checked on 2026-11-16 in 002's research,
R9.

Constitution Principle VI asked for the "latest stable release". Read literally, that
favours 1.15.1 over the version the platform tested together.

## Decision

- An extension that is a member of the Quarkus platform is taken from the platform's
  member BOM, at the version the platform release in use pins. For `quarkus-langchain4j`
  that is 1.13.4 with Quarkus 3.40.1.2.
- Such extensions are upgraded with Quarkus, not on their own.
- The constitution was amended (1.0.1) so that, for platform extensions, "latest stable"
  means the platform-pinned version.
- Extensions that are not in the platform, such as `quarkus-github-api`, still follow the
  plain rule (and ADR-0004's exception).

## Alternatives considered

- **The newest extension release through its own BOM** (ADR-0002's choice). It gets fixes
  sooner, but mixes versions the platform never tested together, and means tracking two
  BOMs.
- **An ADR exception for this one extension only.** Rejected: the same question will come
  back for every platform extension.

## Consequences

- One BOM import per platform member, and no separate version properties.
- New extension features arrive only with a Quarkus upgrade. If a needed feature is missing,
  that is a reason to write a new ADR.
