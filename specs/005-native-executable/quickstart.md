# Quickstart: validating the native executable

## 1. Build (US1)

```bash
./mvnw package -Dnative -DskipTests
# without a local Mandrel:
./mvnw package -Dnative -DskipTests -Dquarkus.native.container-build=true
ls -la target/morning-1.0.0-SNAPSHOT-runner
```

## 2. Smoke test, offline (US2)

```bash
./mvnw verify -Dnative     # add -Dquarkus.native.container-build=true as above
```

Expected: every `*IT` passes (about 70 tests), with no network access.

To check that the test catches a missing registration (SC-003), remove the
`@RegisterForReflection` line from `CiStatusSection`, rerun with `-Dit.test=CiCommandIT`: it fails
with `Cannot construct instance of …CiStatusSection$Tracking`. Restore the line.

## 3. Startup (SC-001)

```bash
time ./target/morning-1.0.0-SNAPSHOT-runner --config examples/zakkak.yaml summary --no-llm
```

Expected: well under 0.1 s once `results/` holds saved results.

## 4. A real run (SC-004), read-only

```bash
QUARKUS_LANGCHAIN4J_ANTHROPIC_API_KEY=... ./target/morning-1.0.0-SNAPSHOT-runner \
  --config examples/zakkak.yaml all --explain
```

Expected: the same kind of output as the JVM build, no native-specific errors. Behind a
TLS-intercepting proxy, add `-Djavax.net.ssl.trustStore=<system Java CA store>` before `--config`.
