# Quickstart: validate coloured output

## Offline (no network, no token)

```bash
./mvnw verify            # all tests; the launch tests' expected output is unchanged (SC-002)
./mvnw verify -Dnative   # the same launch tests against the native executable (SC-005)
```

The new unit tests cover (see [contracts/tty-output.md](contracts/tty-output.md)):

- each view's tones and symbols for every listed value (SC-001);
- the colour decision for terminal / pipe, `NO_COLOR` set, empty and unset, `TERM=dumb` (FR-004);
- styled output with codes and symbols removed equals the uncoloured output (SC-004);
- tables with emoji, CJK and combining characters at widths 60, 92 and 120: every line has the
  same display width (SC-003).

## Live, in a terminal (read-only)

Build once, then run in a real terminal, dark theme and light theme (SC-006):

```bash
./mvnw package -DskipTests
java -jar target/quarkus-app/quarkus-run.jar --config examples/zakkak.yaml all --no-llm
```

Expected: coloured statuses with `✓ ✗ ●`, bold headings, uncoloured borders, aligned tables.

Plain-output checks; each must contain no `ESC` byte (`grep -c $'\e'` prints 0):

```bash
java -jar target/quarkus-app/quarkus-run.jar --config examples/zakkak.yaml all --no-llm | grep -c $'\e'
java -jar target/quarkus-app/quarkus-run.jar --config examples/zakkak.yaml all --no-llm --format tty | grep -c $'\e'
NO_COLOR=1 script -qc 'java -jar target/quarkus-app/quarkus-run.jar --config examples/zakkak.yaml all --no-llm' /dev/null | grep -c $'\e\['
```

(The pipe in the second command also drops OSC-8 links, as today. `script` gives the third a
terminal; any `ESC]8` link codes are expected there, `ESC[` colour codes are not.)

Native: repeat the first run with `target/morning-1.0.0-SNAPSHOT-runner` (built with `./mvnw package -Dnative -DskipTests`) in place of the `java -jar` command
and compare it with the JVM output in the same terminal (FR-011).
