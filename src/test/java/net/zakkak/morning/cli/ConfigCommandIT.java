package net.zakkak.morning.cli;

import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.main.QuarkusMainIntegrationTest;

/** {@link ConfigCommandTest}, run against the native executable. */
@QuarkusMainIntegrationTest
@WithTestResource(ForwardTestProperties.class)
class ConfigCommandIT extends ConfigCommandTest {
}
