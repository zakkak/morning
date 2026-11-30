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
import com.github.tomakehurst.wiremock.verification.LoggedRequest;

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
            "morning.clock.fixed", "morning.github.retry-backoff", "morning.cache-dir", "morning.llm.key-env",
            "quarkus.langchain4j.anthropic.api-key", "quarkus.langchain4j.anthropic.base-url");
    /** Set by surefire (pom.xml). */
    private static final String LLM_SENTINEL = System.getenv("MORNING_TEST_LLM_KEY");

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
        System.setProperty("quarkus.langchain4j.anthropic.api-key", LLM_SENTINEL);
        System.setProperty("quarkus.langchain4j.anthropic.base-url", server.baseUrl() + "/v1/");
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
        System.setProperty("morning.llm.key-env", "MORNING_TEST_LLM_KEY");
        wiremock.register(post(urlEqualTo("/v1/messages")).atPriority(5).willReturn(aResponse()
                .withHeader("Content-Type", "application/json").withBody(Files.readString(FIXTURES.resolve("anthropic/summary.json")))));
    }

    private static List<LoggedRequest> llmRequests() {
        return wiremock.find(WireMock.postRequestedFor(urlEqualTo("/v1/messages")));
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
        return wiremock.find(anyRequestedFor(anyUrl())).size() - llmRequests().size();
    }

    private static void assertNoSecret(LaunchResult result) {
        for (String secret : List.of(SENTINEL, LLM_SENTINEL)) {
            assertFalse(result.getOutput().contains(secret), "secret in stdout");
            assertFalse(result.getErrorOutput().contains(secret), "secret in stderr");
        }
        for (var r : llmRequests()) {
            assertFalse(r.getBodyAsString().contains(SENTINEL), "GitHub token sent to the LLM");
            assertFalse(r.getBodyAsString().contains(LLM_SENTINEL), "LLM key in a request body");
        }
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
                new String[] { "AttemptsAndPeers", "attempts-and-peers.json" })) {
            wiremock.register(post(urlEqualTo("/graphql"))
                    .withRequestBody(matchingJsonPath("$.operationName", equalTo(stub[0])))
                    .willReturn(aResponse().withHeader("Content-Type", "application/json")
                            .withBody(Files.readString(Path.of("src/test/resources/fixtures/my-prs", stub[1])))));
        }
        BaseHistoryStubs.register(wiremock, Path.of("src/test/resources/fixtures/my-prs"));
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

    // ---- US2: the LLM-ranked list ----

    @Test
    void oneCallRanksTheIdsThenCaches(QuarkusMainLauncher launcher) throws IOException {
        seed();
        LaunchResult result = launcher.launch("--config", CONFIG, "summary", "--format", "md");

        assertEquals(0, result.exitCode(), result.getErrorOutput());
        assertEquals(1, llmRequests().size());
        assertEquals(0, githubRequests());
        JsonNode body = JSON.readTree(llmRequests().get(0).getBodyAsString());
        assertEquals("claude-sonnet-5-5", body.path("model").asText());
        assertEquals(4096, body.path("max_tokens").asInt());
        String sent = body.toString();
        assertTrue(sent.contains("untrusted data"), "preamble");
        assertFalse(sent.contains("https://"), "no links go to the LLM");
        assertTrue(sent.length() < 12_000, "about 3k tokens or less of input: " + sent.length());
        String out = result.getOutput();
        assertTrue(out.contains("| # | Item | Why (LLM) |"), out);
        assertTrue(out.contains("| 1 | [Nightly / default Q IT Native (+1)](https://github.com/graalvm/mandrel/actions/runs/1/job/12)"
                + " | New failure in the nightly; nobody owns the watchdog issue |"), out);
        assertTrue(out.contains("| 2 | [quarkusio/quarkus#58610 Fix the native build of the AWT extension]"), out);
        assertTrue(out.contains("- Not ranked by the LLM: [oracle/graal#14954](https://github.com/oracle/graal/pull/14954)"), out);
        assertTrue(out.contains("- More reviews: 2 in Quarkus native-image reviews"), out);
        assertTrue(out.contains("- note: the LLM ranked an unknown or repeated item \"i99\"; ignored"), out);
        assertTrue(out.contains("- LLM: 1 call, 0 cached, 0 skipped; 2,100 input / 400 output tokens"), out);
        assertTrue(out.contains("- LLM total: 1 call (0 cached); 2,100 input / 400 output tokens"), out);
        assertNoSecret(result);

        wiremock.resetRequests();
        LaunchResult again = launcher.launch("--config", CONFIG, "summary", "--format", "json");
        assertEquals(0, again.exitCode(), again.getErrorOutput());
        assertEquals(0, llmRequests().size(), "SC-001: a warm run makes no call");
        JsonNode summary = documents(again.getOutput()).get(0);
        assertEquals("CACHED", summary.path("llmState").asText());
        assertEquals(List.of("i3", "i1"), summary.path("ranked").valueStream().map(r -> r.path("id").asText()).toList());
        assertEquals("llm", summary.path("ranked").get(0).path("source").asText());
        assertEquals(1, summary.path("runTotal").path("cachedHits").asInt());
    }

    @Test
    void withoutTheLlm(QuarkusMainLauncher launcher) throws IOException {
        seed();
        LaunchResult result = launcher.launch("--config", CONFIG, "summary", "--no-llm", "--format", "md");
        assertEquals(0, result.exitCode(), result.getErrorOutput());
        assertEquals(0, llmRequests().size());
        assertTrue(result.getOutput().contains("| # | Category | Item | Reason |"), result.getOutput());

        System.setProperty("morning.llm.key-env", "MORNING_TEST_NO_SUCH_KEY");
        LaunchResult noKey = launcher.launch("--config", CONFIG, "summary");
        assertEquals(2, noKey.exitCode());
        assertTrue(noKey.getErrorOutput().contains("LLM API key not found"), noKey.getErrorOutput());
    }

    @Test
    void llmErrorKeepsTheRuleList(QuarkusMainLauncher launcher) throws IOException {
        seed();
        wiremock.register(post(urlEqualTo("/v1/messages")).atPriority(1).willReturn(aResponse().withStatus(500)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"type\":\"error\",\"error\":{\"type\":\"api_error\",\"message\":\"secret detail\"}}")));
        LaunchResult result = launcher.launch("--config", CONFIG, "summary", "--format", "md");

        assertEquals(1, result.exitCode());
        assertTrue(result.getOutput().contains("| # | Category | Item | Reason |"), result.getOutput());
        assertTrue(result.getOutput().contains("- LLM ranking: not analysed (LLM error)"), result.getOutput());
        String err = result.getErrorOutput();
        assertTrue(err.contains("morning: LLM request failed (HTTP 500); remaining summary ranking not analysed."), err);
        assertFalse(err.contains("secret detail"), err);
        assertNoSecret(result);
    }

    @Test
    void allWithoutASummaryStillPrintsTheTotal(QuarkusMainLauncher launcher) throws IOException {
        for (String[] stub : List.of(new String[] { "MyPrs", "search.json" }, new String[] { "PrChecksPage", "checks-page.json" },
                new String[] { "AttemptsAndPeers", "attempts-and-peers.json" })) {
            wiremock.register(post(urlEqualTo("/graphql"))
                    .withRequestBody(matchingJsonPath("$.operationName", equalTo(stub[0])))
                    .willReturn(aResponse().withHeader("Content-Type", "application/json")
                            .withBody(Files.readString(Path.of("src/test/resources/fixtures/my-prs", stub[1])))));
        }
        BaseHistoryStubs.register(wiremock, Path.of("src/test/resources/fixtures/my-prs"));
        LaunchResult result = launcher.launch("--config", "src/test/resources/config/summary-none.yaml", "--format", "md");

        assertEquals(0, result.exitCode(), result.getErrorOutput());
        assertTrue(result.getOutput().strip().endsWith("LLM total: 0 calls (0 cached); 0 input / 0 output tokens"),
                result.getOutput());
    }
}
