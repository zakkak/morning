# 0011. Native image: register JSON roots, guard with native launch tests

- Status: accepted
- Date: 2026-11-27

## Context

`morning` builds as a native executable with Mandrel (spec 005). Jackson reads and writes records
by reflection: the config, the cache entries, the saved results and the LLM inputs. A native
image keeps reflection data only for registered classes. In the spike, the config failed to load
because a nested config record was not registered. The checked-in GraphQL documents and prompts
were missing too.

Such a miss shows up only at run time, in the native executable, and only on the code path that
needs it. The JVM build and its tests cannot see it.

## Decision

- **Register the roots:** annotate the 11 types where JSON reading or writing starts with
  `@RegisterForReflection(registerFullHierarchy = true)`. Quarkus then registers each root and
  walks field types, record accessors, generic type arguments and nested classes from it.
  - Config: `ConfigFile`, `MyPrsSection`, `CiStatusSection`, `ReviewCandidatesSection`,
    `SummarySection`. The walk does not go from the `Section` interface to its implementations,
    so each section record is a root.
  - Cache: `Entries` (its nested records follow) and `SavedResult`.
  - LLM inputs, serialized for the prompt and the cache key: `CiRootCauseInput`,
    `ReviewHintInput`, `SummaryInput`, `PrRelatednessInput`.
  - The LLM outputs are registered by quarkus-langchain4j as AI-service return types.
- **Include the resources:** `quarkus.native.resources.includes=graphql/**,prompts/**`.
- **Guard with native launch tests:**
  - every `@QuarkusMainTest` class has an empty `@QuarkusMainIntegrationTest` subclass (`*IT`);
  - `./mvnw verify -Dnative` builds the executable and runs those ITs against it, offline, with
    the same fixtures and assertions;
  - the default `./mvnw verify` skips them and needs no Mandrel.

## Alternatives considered

- **One class listing every JSON-bound type by name** (48 entries in a first version). Out of
  date at the next new record, and its guard test could only check "every record in a package",
  which is not the same set.
- **`-H:Preserve=package=…`.** One line, but experimental in Mandrel 25, and it keeps every class
  of the package.
- **Adding Jackson annotations (`@JsonCreator`) for their registration side effect.** Works, but
  hides why the annotation is there.
- **A build step in a custom Quarkus extension** that finds the types. Too much machinery for 11
  annotations.
- **A plain JUnit test that starts the executable with `ProcessBuilder`.** Full control, but it
  would duplicate every launch test's fixture setup.
- **A separate smoke config with its own fixtures.** Less coverage, more to maintain.

## Consequences

- A type reachable from a root needs nothing. A new root (a cache file outside `Entries`, a fifth
  LLM input, a new section type) needs the annotation. A new run-time resource directory needs
  the includes.
- Only `./mvnw verify -Dnative` catches a miss, so run it before merging a change that adds a
  JSON-bound type or a resource. Removing any one root's annotation fails at least one IT
  (005 research R4).
- Launch tests must set what the launched binary needs as `morning.*` or `quarkus.*` system
  properties or failsafe environment variables. `ForwardTestProperties` forwards the `morning.*`
  ones.
