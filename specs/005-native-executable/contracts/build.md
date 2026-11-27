# Contract: building and testing natively

| Command | Needs | Does |
|---|---|---|
| `./mvnw verify` | JDK 25 | JVM build and all JVM tests. No Mandrel, no `*IT`. Unchanged. |
| `./mvnw package -Dnative -DskipTests` | Mandrel 25 (`native-image` on `PATH` or `GRAALVM_HOME`) | Builds `target/morning-1.0.0-SNAPSHOT-runner`. |
| `… -Dquarkus.native.container-build=true` | a container runtime | Same, inside Quarkus's default Mandrel builder image. |
| `./mvnw verify -Dnative` | as above | Native build, then every `*IT` against the executable. |

The executable takes the same arguments as `java -jar target/quarkus-app/quarkus-run.jar`.
`-Dkey=value` arguments before the subcommand set configuration, as `java -D…` does.

Trust store, when a TLS-intercepting proxy is in the way:
`-Djavax.net.ssl.trustStore=<system Java CA store>`. Certificate verification is never disabled.
