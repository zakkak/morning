package net.zakkak.morning.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;

import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainLauncher;
import io.quarkus.test.junit.main.QuarkusMainTest;

/**
 * Loading the reference config and reporting config errors, through the launched application
 * (005 research R5): in the native executable this exercises YAML parsing, every section record
 * and Bean Validation. {@code ConfigLoaderTest} covers the rules themselves.
 */
@QuarkusMainTest
class ConfigCommandTest {

    private static final String SENTINEL = "morning-test-sentinel-token";
    /** Set by surefire and failsafe (pom.xml). */
    private static final String LLM_SENTINEL = System.getenv("MORNING_TEST_LLM_KEY");
    private static final List<String> PROPERTIES = List.of("morning.github.graphql-url", "morning.github.api-url",
            "morning.cache-dir");

    static WireMockServer server;
    static WireMock wiremock;
    Path cacheDir;

    @BeforeAll
    static void start() {
        server = new WireMockServer(options().bindAddress("127.0.0.1").dynamicPort());
        server.start();
        wiremock = new WireMock("127.0.0.1", server.port());
        System.setProperty("morning.github.graphql-url", server.baseUrl() + "/graphql");
        System.setProperty("morning.github.api-url", server.baseUrl());
    }

    @AfterAll
    static void stop() {
        PROPERTIES.forEach(System::clearProperty);
        server.stop();
    }

    @BeforeEach
    void setUp() throws IOException {
        wiremock.resetRequests();
        cacheDir = Files.createTempDirectory("morning-cache");
        System.setProperty("morning.cache-dir", cacheDir.toString());
    }

    @AfterEach
    void cleanCache() throws IOException {
        try (var files = Files.walk(cacheDir)) {
            files.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        }
    }

    private static void assertNoSecretAndNoRequest(LaunchResult result) {
        for (String secret : List.of(SENTINEL, LLM_SENTINEL)) {
            assertFalse(result.getOutput().contains(secret), "secret in stdout");
            assertFalse(result.getErrorOutput().contains(secret), "secret in stderr");
        }
        assertEquals(0, wiremock.find(anyRequestedFor(anyUrl())).size(), "no request expected");
    }

    @Test
    void referenceConfigLoads(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("--config", "examples/zakkak.yaml", "summary", "--no-llm", "--format", "md");

        assertEquals(0, result.exitCode(), result.getErrorOutput());
        assertTrue(result.getOutput().contains("no results yet"), result.getOutput());
        assertNoSecretAndNoRequest(result);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "unknown-key.yaml       | morning.sections[0].include-org: unknown key; expected one of: exclude-orgs, include-orgs, name",
            "bad-enum.yaml          | morning.sections[0].order[1]: invalid value; expected one of: changes-requested, my-ci-failures, new-ci-failures, needs-owner, reviews",
            "ci-bad-issue-keys.yaml | morning.sections[0].tracking.issue-keys: unknown key; replaced by \"issues\"",
    })
    void configErrors(String file, String message, QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("--config", "src/test/resources/config/" + file, "summary", "--no-llm");

        assertEquals(2, result.exitCode(), result.getErrorOutput());
        assertTrue(result.getErrorOutput().contains("invalid configuration"), result.getErrorOutput());
        assertTrue(result.getErrorOutput().contains(message), result.getErrorOutput());
        assertNoSecretAndNoRequest(result);
    }
}
