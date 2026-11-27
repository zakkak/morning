package net.zakkak.morning.cli;

import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.main.QuarkusMainIntegrationTest;

/** {@link CiCommandTest}, run against the native executable. */
@QuarkusMainIntegrationTest
@WithTestResource(ForwardTestProperties.class)
class CiCommandIT extends CiCommandTest {
}
