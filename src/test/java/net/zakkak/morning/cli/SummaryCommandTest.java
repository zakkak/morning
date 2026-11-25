package net.zakkak.morning.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;

import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainLauncher;
import io.quarkus.test.junit.main.QuarkusMainTest;
import net.zakkak.morning.cache.ResultStore;

/**
 * End-to-end for spec 004: the summary from saved results (src/test/resources/fixtures/summary; its
 * README lists the expected items).
 */
@QuarkusMainTest
class SummaryCommandTest {

    private static final String SENTINEL = "morning-test-sentinel-token";
    static final String CONFIG = "src/test/resources/config/summary-e2e.yaml";
    static final Path FIXTURES = Path.of("src/test/resources/fixtures/summary");
    static final ObjectMapper JSON = new ObjectMapper();
    static final Instant NOW = Instant.parse("2026-11-25T08:05:00Z");
    private static final List<String> PROPERTIES = List.of("morning.github.graphql-url", "morning.github.api-url",
            "morning.clock.fixed", "morning.github.retry-backoff", "morning.cache-dir");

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
        System.setProperty("morning.clock.fixed", NOW.toString());
        System.setProperty("morning.github.retry-backoff", "0s");
    }

    @AfterAll
    static void stop() {
        PROPERTIES.forEach(System::clearProperty);
        server.stop();
    }

    @BeforeEach
    void setUp() throws IOException {
        wiremock.resetMappings();
        wiremock.resetRequests();
        cacheDir = Files.createTempDirectory("morning-cache");
        System.setProperty("morning.cache-dir", cacheDir.toString());
    }

    @AfterEach
    void cleanCache() throws IOException {
        try (var files = Files.walk(cacheDir)) {
            files.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        }
    }

    /** Saves the three fixture documents, as `morning all` would have done earlier today. */
    void seed() throws IOException {
        ResultStore store = new ResultStore(cacheDir);
        store.save("My PRs", "my-prs", JSON.readTree(FIXTURES.resolve("my-prs.json").toFile()),
                Instant.parse("2026-11-25T08:02:00Z"));
        store.save("Mandrel CI", "ci-status", JSON.readTree(FIXTURES.resolve("ci-status.json").toFile()),
                Instant.parse("2026-11-25T08:03:00Z"));
        store.save("Quarkus native-image reviews", "review-candidates",
                JSON.readTree(FIXTURES.resolve("reviews.json").toFile()), Instant.parse("2026-11-24T07:40:00Z"));
    }

    static List<JsonNode> documents(String output) throws IOException {
        List<JsonNode> docs = new ArrayList<>();
        try (var parser = JSON.createParser(output)) {
            JSON.readValues(parser, JsonNode.class).forEachRemaining(docs::add);
        }
        return docs;
    }

    private static int githubRequests() {
        return wiremock.find(anyRequestedFor(anyUrl())).size();
    }

    private static void assertNoSecret(LaunchResult result) {
        assertFalse(result.getOutput().contains(SENTINEL), "token in stdout");
        assertFalse(result.getErrorOutput().contains(SENTINEL), "token in stderr");
    }

    @Test
    void summaryReadsSavedResultsOnly(QuarkusMainLauncher launcher) throws IOException {
        seed();
        LaunchResult result = launcher.launch("--config", CONFIG, "summary", "--no-llm", "--format", "md");

        assertEquals(0, result.exitCode(), result.getErrorOutput());
        String out = result.getOutput();
        // Scenario 1 (FR-002): no GitHub request
        assertEquals(0, githubRequests());
        assertTrue(out.contains("## Summary: from My PRs 08:02, Mandrel CI 08:03, Quarkus native-image reviews 11-24 07:40 (1 day old)"),
                out);
        assertTrue(out.contains("| # | Category | Item | Reason |"), out);
        assertTrue(out.contains("| 1 | changes requested | [quarkusio/quarkus#58610 Fix the native build of the AWT extension]"
                + "(https://github.com/quarkusio/quarkus/pull/58610) | changes requested |"), out);
        assertTrue(out.contains("| 2 | my CI failure |"), out);
        assertTrue(out.contains("| failing: lint, unit |"), out);
        assertTrue(out.contains("| 3 | new CI failure |"), out);
        assertTrue(out.contains("| 5 | needs owner | [oracle/graal#12345 Watchdog fires in the heap dump test]"), out);
        assertTrue(out.contains("| 10 | review |"), out);
        assertTrue(out.contains("|  |  | and 2 more in Quarkus native-image reviews |  |"), out);
        assertTrue(out.contains("- LLM total: 0 calls (0 cached); 0 input / 0 output tokens"), out);
        assertNoSecret(result);
    }

    @Test
    void omittedCategoriesComeLast(QuarkusMainLauncher launcher) throws IOException {
        seed();
        LaunchResult result = launcher.launch("--config", "src/test/resources/config/summary-order.yaml", "summary",
                "--no-llm", "--format", "json");

        assertEquals(0, result.exitCode(), result.getErrorOutput());
        JsonNode summary = documents(result.getOutput()).get(0);
        assertEquals("morning.summary/1", summary.path("schema").asText());
        assertEquals(List.of("REVIEWS", "NEEDS_OWNER", "CHANGES_REQUESTED", "MY_CI_FAILURES", "NEW_CI_FAILURES"),
                summary.path("items").valueStream().map(i -> i.path("category").asText()).distinct().toList());
        assertEquals("i1", summary.path("items").get(0).path("id").asText());
        assertTrue(summary.path("ranked").isEmpty());
        assertTrue(summary.path("llm").isNull());
    }

    @Test
    void allRendersTheOthersWhenOneFails(QuarkusMainLauncher launcher) throws IOException {
        seed();
        // my-prs works (001 fixtures); ci-status and review-candidates get 404s from GitHub
        for (String[] stub : List.of(new String[] { "MyPrs", "search.json" }, new String[] { "PrChecksPage", "checks-page.json" },
                new String[] { "BaseAndAttempts", "base-and-attempts.json" })) {
            wiremock.register(post(urlEqualTo("/graphql"))
                    .withRequestBody(matchingJsonPath("$.operationName", equalTo(stub[0])))
                    .willReturn(aResponse().withHeader("Content-Type", "application/json")
                            .withBody(Files.readString(Path.of("src/test/resources/fixtures/my-prs", stub[1])))));
        }
        LaunchResult result = launcher.launch("--config", CONFIG, "--no-llm", "--format", "md");

        assertEquals(1, result.exitCode(), result.getErrorOutput());
        String out = result.getOutput();
        assertTrue(out.contains("## My PRs (9 open)"), out);
        // Scenario 2: the failure is reported in the summary, which falls back on the earlier results
        assertTrue(out.contains("Mandrel CI failed at 08:05 ("), out);
        assertTrue(out.contains("); showing 11-25 08:03"), out);
        assertTrue(out.contains("Quarkus native-image reviews failed at 08:05 ("), out);
        assertTrue(out.contains("needs owner"), "CI items from the earlier result: " + out);
        assertTrue(out.indexOf("## My PRs") < out.indexOf("## Summary"), "the summary comes last");
        assertNoSecret(result);
    }

    @Test
    void noResultsYet(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("--config", CONFIG, "summary", "--no-llm", "--format", "md");

        assertEquals(0, result.exitCode(), result.getErrorOutput());
        assertTrue(result.getOutput().contains("My PRs: no results yet, Mandrel CI: no results yet"), result.getOutput());
        assertTrue(result.getOutput().contains("Nothing to do."), result.getOutput());
    }

    @Test
    void summaryIsOptIn(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("--config", "src/test/resources/config/summary-none.yaml", "summary", "--no-llm");

        assertEquals(2, result.exitCode());
        assertTrue(result.getErrorOutput().contains("no summary section configured"), result.getErrorOutput());
    }
}
