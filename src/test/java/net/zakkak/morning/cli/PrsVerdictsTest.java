package net.zakkak.morning.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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
import net.zakkak.morning.ci.CiFixtures;

/**
 * End-to-end spec 001 US2 (src/test/resources/fixtures/my-prs/relatedness): scenarios 1–3, the edge
 * cases, {@code --no-llm}, SC-003, and the budget order with a ci-status section (research R17).
 */
@QuarkusMainTest
class PrsVerdictsTest {

    private static final String SENTINEL = "morning-test-sentinel-token";
    private static final String LLM_SENTINEL = System.getenv("MORNING_TEST_LLM_KEY");
    private static final String CONFIG = "src/test/resources/config/e2e.yaml";
    private static final String FIXTURES = "src/test/resources/fixtures/my-prs/relatedness/";
    private static final String REPO = "/repos/example-org/alpha";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final List<String> PROPERTIES = List.of("morning.github.api-url", "morning.github.graphql-url",
            "morning.cache-dir", "morning.github.retry-backoff", "morning.llm.key-env", "morning.clock.fixed",
            "quarkus.langchain4j.anthropic.api-key", "quarkus.langchain4j.anthropic.base-url");
    private static final String LOG_IT = """
            2026-11-25T10:00:00.0000000Z [INFO] Running org.example.ReflectionParserTest
            2026-11-25T10:00:01.0000000Z [ERROR] Tests run: 4, Failures: 1, Errors: 0, Skipped: 0, Time elapsed: 0.5 s <<< FAILURE!
            2026-11-25T10:00:01.0000000Z [ERROR]   ReflectionParserTest.parsesArrays:42 expected: <3> but was: <2>
            """;
    private static final String LOG_DOCS = """
            2026-11-25T10:00:00.0000000Z Error: Could not transfer artifact org.example:site:1.0 from central: Read timed out
            """;

    static WireMockServer server;
    static WireMock wiremock;
    Path cacheDir;

    @BeforeAll
    static void start() {
        server = new WireMockServer(options().bindAddress("127.0.0.1").dynamicPort());
        server.start();
        wiremock = new WireMock("127.0.0.1", server.port());
        System.setProperty("morning.github.api-url", server.baseUrl());
        System.setProperty("morning.github.graphql-url", server.baseUrl() + "/graphql");
        System.setProperty("morning.github.retry-backoff", "10ms");
        System.setProperty("morning.llm.key-env", "MORNING_TEST_LLM_KEY");
        System.setProperty("quarkus.langchain4j.anthropic.api-key", LLM_SENTINEL);
        System.setProperty("quarkus.langchain4j.anthropic.base-url", server.baseUrl() + "/v1/");
    }

    @AfterAll
    static void stop() {
        PROPERTIES.forEach(System::clearProperty);
        server.stop();
    }

    @BeforeEach
    void stubs() throws IOException {
        wiremock.resetMappings();
        wiremock.resetRequests();
        graphql("MyPrs", "search.json");
        graphql("AttemptsAndPeers", "attempts-and-peers.json");
        BaseHistoryStubs.register(wiremock, Path.of(FIXTURES));
        graphql("PrRelatedness", "pr-relatedness.json");
        wiremock.register(get(urlPathEqualTo(REPO)).willReturn(aResponse().withHeader("Content-Type", "application/json")
                .withBody("{\"full_name\": \"example-org/alpha\", \"name\": \"alpha\", \"owner\": {\"login\": \"example-org\"}, \"url\": \"" + server.baseUrl() + REPO + "\"}")));
        job(501, LOG_IT);
        job(502, LOG_IT);
        job(503, null);
        job(601, LOG_DOCS);
        anthropic(10, "IT (ubuntu)", "related-high.json");
        anthropic(10, "docs build", "not-related-high.json");
        cacheDir = Files.createTempDirectory("morning-cache");
        System.setProperty("morning.cache-dir", cacheDir.toString());
        System.setProperty("morning.llm.key-env", "MORNING_TEST_LLM_KEY");
    }

    @AfterEach
    void clean() throws IOException {
        try (var files = Files.walk(cacheDir)) {
            files.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        }
    }

    private static void graphql(String operation, String fixture) throws IOException {
        wiremock.register(post(urlEqualTo("/graphql")).withRequestBody(matchingJsonPath("$.operationName", equalTo(operation)))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(Files.readString(Path.of(FIXTURES, fixture)))));
    }

    /** A job by ID and its log; a null log is expired (HTTP 410). */
    private static void job(long id, String log) {
        String body = """
                {"id": %1$d, "run_id": 90, "name": "job %1$d", "status": "completed", "conclusion": "failure",
                 "html_url": "https://github.com/example-org/alpha/actions/runs/90/job/%1$d",
                 "url": "%2$s/repos/example-org/alpha/actions/jobs/%1$d"}""".formatted(id, server.baseUrl());
        wiremock.register(get(urlPathEqualTo(REPO + "/actions/jobs/" + id))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(body)));
        wiremock.register(get(urlPathEqualTo(REPO + "/actions/jobs/" + id + "/logs"))
                .willReturn(log == null ? aResponse().withStatus(410).withBody("{\"message\": \"Gone\"}") : aResponse().withBody(log)));
    }

    private static void anthropic(int priority, String bodyContains, String fixture) throws IOException {
        wiremock.register(post(urlPathEqualTo("/v1/messages")).atPriority(priority).withRequestBody(containing(bodyContains))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(Files.readString(Path.of(FIXTURES, "anthropic", fixture)))));
    }

    private static List<LoggedRequest> llmRequests() {
        return wiremock.find(postRequestedFor(urlPathEqualTo("/v1/messages")));
    }

    private static int restRequests() {
        return wiremock.find(getRequestedFor(urlPathMatching(REPO + "(/.*)?"))).size();
    }

    private static List<JsonNode> documents(String output) throws IOException {
        List<JsonNode> docs = new ArrayList<>();
        try (var parser = JSON.createParser(output)) {
            JSON.readValues(parser, JsonNode.class).forEachRemaining(docs::add);
        }
        return docs;
    }

    private static JsonNode pr(JsonNode doc, int number) {
        for (JsonNode p : doc.path("prs")) {
            if (p.path("number").asInt() == number) {
                return p;
            }
        }
        throw new AssertionError("no PR " + number);
    }

    private static JsonNode verdict(JsonNode pr, String check) {
        for (JsonNode f : pr.path("failures")) {
            if (f.path("check").asText().equals(check)) {
                return f.path("verdict");
            }
        }
        throw new AssertionError("no check " + check);
    }

    private static void assertNoSecret(LaunchResult result) {
        for (String secret : List.of(SENTINEL, LLM_SENTINEL)) {
            assertFalse(result.getOutput().contains(secret), "secret in stdout");
            assertFalse(result.getErrorOutput().contains(secret), "secret in stderr");
            for (LoggedRequest r : llmRequests()) {
                assertFalse(r.getBodyAsString().contains(secret), "secret in an LLM request body");
            }
        }
    }

    /** US2 scenarios 1 and 3, research R13 and R19, SC-003. */
    @Test
    void oneCallPerSignatureAndTheSortFollows(QuarkusMainLauncher launcher) throws IOException {
        LaunchResult result = launcher.launch("--config", CONFIG, "prs", "--format", "json", "--section", "Mine");
        assertEquals(0, result.exitCode(), result.getErrorOutput());
        assertNoSecret(result);
        assertEquals(2, llmRequests().size(), "#11's two IT checks share one signature; #12 has one");
        assertTrue(llmRequests().stream().noneMatch(r -> r.getBodyAsString().contains("IT (windows)")), "expired log: no call");

        JsonNode doc = documents(result.getOutput()).get(0);
        JsonNode p11 = pr(doc, 11);
        JsonNode ubuntu = verdict(p11, "IT (ubuntu)");
        assertEquals("ANALYSED", ubuntu.path("state").asText());
        assertEquals("RELATED", ubuntu.path("related").asText());
        assertEquals("HIGH", ubuntu.path("confidence").asText());
        assertEquals(ubuntu, verdict(p11, "IT (macos)"), "same signature, same verdict and number");
        assertEquals("NOT_ANALYSED_NO_LOG", verdict(p11, "IT (windows)").path("state").asText());
        assertEquals("CI_FAILURE", p11.path("group").asText());
        assertTrue(p11.path("actions").toString().contains("FIX_CI"));

        JsonNode p12 = pr(doc, 12);
        assertEquals("NOT_RELATED", verdict(p12, "docs build").path("related").asText());
        assertEquals("OTHER", p12.path("group").asText(), "a HIGH not-related verdict moves the PR out of the CI group");
        assertFalse(p12.path("actions").toString().contains("FIX_CI"));
        assertEquals(List.of(11, 12), doc.path("prs").valueStream().map(p -> p.path("number").asInt()).toList());
        assertEquals(2, doc.path("llm").path("calls").asInt());
        // R13: 1 search + 1 attempts-and-peers + 1 base branch + 1 files request; 1 REST for the
        // repository and 2 per uncached job (501, 502, 503, 601)
        assertEquals(4 + 1 + 8, doc.path("apiRequests").asInt());
        assertEquals(1 + 8, restRequests());
    }

    /** US2 scenario 2: cached verdicts and excerpts; FR-009's list in tty and md. */
    @Test
    void secondRunIsCachedAndTheListIsShown(QuarkusMainLauncher launcher) {
        LaunchResult first = launcher.launch("--config", CONFIG, "prs", "--format", "md", "--section", "Mine");
        assertEquals(0, first.exitCode(), first.getErrorOutput());
        int rest = restRequests();
        LaunchResult second = launcher.launch("--config", CONFIG, "prs", "--format", "tty", "--width", "160", "--section", "Mine");
        assertEquals(0, second.exitCode(), second.getErrorOutput());
        assertEquals(2, llmRequests().size(), "no new LLM call");
        // only the expired log (503) is looked up again: the repository, the job and the log
        assertEquals(rest + 3, restRequests(), "no other job or log request");
        String tty = second.getOutput();
        assertTrue(tty.contains("related (high) [1]: IT (ubuntu); IT"), tty);
        assertTrue(tty.contains("not analysed (no log): IT (windows)"), tty);
        assertTrue(tty.contains("not related (high) [2]: docs build"), tty);
        assertTrue(tty.contains("Verdicts (LLM):"), tty);
        assertTrue(tty.contains("[1] example-org/alpha#11, 2 checks: related (high). ReflectionParserTest fails"), tty);
        assertTrue(tty.contains("[2] example-org/alpha#12, 1 check: not related (high)."), tty);
        assertTrue(tty.contains("LLM: 0 calls, 2 cached, 0 skipped"), tty);
        String md = first.getOutput();
        assertTrue(md.contains("Verdicts (LLM):\n\n- [1] example-org/alpha#11"), md);
    }

    /** US2 scenario 3: MEDIUM keeps the PR in the CI group. */
    @Test
    void mediumConfidenceKeepsThePrInTheCiGroup(QuarkusMainLauncher launcher) throws IOException {
        anthropic(1, "docs build", "not-related-medium.json");
        LaunchResult result = launcher.launch("--config", CONFIG, "prs", "--format", "json", "--section", "Mine");
        assertEquals(0, result.exitCode(), result.getErrorOutput());
        JsonNode p12 = pr(documents(result.getOutput()).get(0), 12);
        assertEquals("MEDIUM", verdict(p12, "docs build").path("confidence").asText());
        assertEquals("CI_FAILURE", p12.path("group").asText());
    }

    @Test
    void noLlmMakesNoCallAndDownloadsNothing(QuarkusMainLauncher launcher) throws IOException {
        LaunchResult result = launcher.launch("--config", CONFIG, "prs", "--format", "json", "--no-llm", "--section", "Mine");
        assertEquals(0, result.exitCode(), result.getErrorOutput());
        assertEquals(0, llmRequests().size());
        assertEquals(0, restRequests());
        JsonNode doc = documents(result.getOutput()).get(0);
        assertEquals("NOT_ANALYSED", verdict(pr(doc, 12), "docs build").path("state").asText());
        assertEquals("CI_FAILURE", pr(doc, 12).path("group").asText());
        assertTrue(doc.path("llm").isNull());
        assertEquals(3, doc.path("apiRequests").asInt(), "SC-001: search, attempts-and-peers, 1 base branch");
    }

    @Test
    void noKeyIsAUsageError(QuarkusMainLauncher launcher) {
        System.setProperty("morning.llm.key-env", "MORNING_TEST_NO_SUCH_KEY");
        LaunchResult result = launcher.launch("--config", CONFIG, "prs", "--section", "Mine");
        assertEquals(2, result.exitCode());
        assertTrue(result.getErrorOutput().contains("LLM API key not found"), result.getErrorOutput());
        assertTrue(wiremock.find(postRequestedFor(urlEqualTo("/graphql"))).isEmpty(), "before any API call");
    }

    @Test
    void unreadableAnswerIsThatSignaturesProblem(QuarkusMainLauncher launcher) throws IOException {
        anthropic(1, "IT (ubuntu)", "unreadable.json");
        LaunchResult result = launcher.launch("--config", CONFIG, "prs", "--format", "json", "--section", "Mine");
        assertEquals(0, result.exitCode(), result.getErrorOutput());
        JsonNode doc = documents(result.getOutput()).get(0);
        assertEquals("NOT_ANALYSED_UNREADABLE", verdict(pr(doc, 11), "IT (ubuntu)").path("state").asText());
        assertEquals("ANALYSED", verdict(pr(doc, 12), "docs build").path("state").asText());
    }

    @Test
    void rejectedKeyIsReportedOnceAndTheTableIsPrinted(QuarkusMainLauncher launcher) {
        wiremock.register(post(urlPathEqualTo("/v1/messages")).atPriority(1)
                .willReturn(aResponse().withStatus(401).withHeader("Content-Type", "application/json")
                        .withBody("{\"type\": \"error\", \"error\": {\"type\": \"authentication_error\", \"message\": \"invalid x-api-key\"}}")));
        LaunchResult result = launcher.launch("--config", CONFIG, "prs", "--format", "md", "--section", "Mine");
        assertEquals(1, result.exitCode());
        assertNoSecret(result);
        assertEquals(1, result.getErrorOutput().lines().filter(l -> l.contains("LLM API key rejected")).count(), result.getErrorOutput());
        assertTrue(result.getOutput().contains("not analysed (LLM error)"), result.getOutput());
        assertTrue(result.getOutput().contains("example-org/alpha#12"));
    }

    @Test
    void budgetSkipsTheRestWithANote(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("--config", CONFIG, "prs", "--format", "md", "--max-llm-calls", "1", "--section", "Mine");
        assertEquals(0, result.exitCode(), result.getErrorOutput());
        assertEquals(1, llmRequests().size());
        assertTrue(result.getOutput().contains("not analysed (budget): docs build"), result.getOutput());
        assertTrue(result.getOutput().contains("note: 1 failure not analysed (budget 1)"), result.getOutput());
    }

    /** Research R17: my PRs first in the budget, then the CI root causes. */
    @Test
    void myPrsComeFirstInTheBudget(QuarkusMainLauncher launcher) throws IOException {
        CiFixtures ci = new CiFixtures(wiremock, server.baseUrl());
        ci.stubRest();
        ci.stubGraphql();
        CiCommandTest.stubAnthropic(wiremock, ci);
        System.setProperty("morning.clock.fixed", "2026-11-16T08:00:00Z");
        try {
            LaunchResult result = launcher.launch("--config", "src/test/resources/config/prs-ci-e2e.yaml", "all", "--format", "json",
                    "--max-llm-calls", "3");
            assertEquals(0, result.exitCode(), result.getErrorOutput());
            List<JsonNode> docs = documents(result.getOutput());
            assertEquals("morning.my-prs/1", docs.get(0).path("schema").asText());
            assertEquals(2, docs.get(0).path("llm").path("calls").asInt());
            assertEquals(1, docs.get(1).path("llm").path("calls").asInt(), "the CI step gets what is left");
            assertTrue(docs.get(1).path("llm").path("skippedBudget").asInt() > 0, "the other CI signatures wait");
        } finally {
            System.clearProperty("morning.clock.fixed");
        }
    }
}
