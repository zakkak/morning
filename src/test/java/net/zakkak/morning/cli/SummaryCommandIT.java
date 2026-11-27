package net.zakkak.morning.cli;

import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.main.QuarkusMainIntegrationTest;

/** {@link SummaryCommandTest}, run against the native executable. */
@QuarkusMainIntegrationTest
@WithTestResource(ForwardTestProperties.class)
class SummaryCommandIT extends SummaryCommandTest {
}
