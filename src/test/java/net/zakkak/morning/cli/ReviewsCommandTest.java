package net.zakkak.morning.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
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
import java.util.Map;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;

import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainLauncher;
import io.quarkus.test.junit.main.QuarkusMainTest;

/**
 * End-to-end: the real CLI against WireMock fixtures (src/test/resources/fixtures/review-candidates;
 * its README has the expected scores). Covers spec 003 US1 scenarios 1-8, the edge cases and SC-001.
 */
@QuarkusMainTest
class ReviewsCommandTest {

    /** Set by surefire (pom.xml) as GITHUB_TOKEN. */
    private static final String SENTINEL = "morning-test-sentinel-token";
    static final String CONFIG = "src/test/resources/config/reviews-e2e.yaml";
    static final String FIXTURES = "src/test/resources/fixtures/review-candidates";
    static final ObjectMapper JSON = new ObjectMapper();
    private static final List<String> PROPERTIES = List.of("morning.github.graphql-url", "morning.clock.fixed",
            "morning.github.retry-backoff", "morning.cache-dir", "morning.llm.key-env",
            "quarkus.langchain4j.anthropic.api-key", "quarkus.langchain4j.anthropic.base-url");
    /** Set by surefire (pom.xml); the LLM key the app is given. */
    private static final String LLM_SENTINEL = System.getenv("MORNING_TEST_LLM_KEY");
    private static final String BODY_TOKEN = "ghp_" + "Z".repeat(36);
    private static final String WEIGHTS = "src/test/resources/config/reviews-weights.yaml";

    static WireMockServer server;
    static WireMock wiremock;
    private Path cacheDir;

    @BeforeAll
    static void startGitHub() {
        server = new WireMockServer(options().bindAddress("127.0.0.1").dynamicPort());
        server.start();
        wiremock = new WireMock("127.0.0.1", server.port());
        System.setProperty("morning.github.graphql-url", server.baseUrl() + "/graphql");
        System.setProperty("morning.clock.fixed", "2026-11-24T08:00:00Z");
        System.setProperty("morning.github.retry-backoff", "0s");
        System.setProperty("quarkus.langchain4j.anthropic.api-key", LLM_SENTINEL);
        System.setProperty("quarkus.langchain4j.anthropic.base-url", server.baseUrl() + "/v1/");
    }

    @AfterAll
    static void stopGitHub() {
        PROPERTIES.forEach(System::clearProperty);
        server.stop();
    }

    @BeforeEach
    void stubs() throws IOException {
        wiremock.resetMappings();
        wiremock.resetRequests();
        stub("ReviewScan", null, fixture("scan-page-1.json"));
        stub("ReviewScan", "cursor-1", fixture("scan-page-2.json"));
        stub("ReviewDetails", null, fixture("details.json"));
        wiremock.register(post(urlEqualTo("/graphql")).atPriority(1)
                .withRequestBody(matchingJsonPath("$.operationName", equalTo("ReviewDetails")))
                .withRequestBody(matchingJsonPath("$.variables.explain", equalTo("true")))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(fixture("details-explain.json"))));
        wiremock.register(post(urlEqualTo("/v1/messages")).atPriority(5)
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(fixture("anthropic/hint.json"))));
        System.setProperty("morning.llm.key-env", "MORNING_TEST_LLM_KEY");
        cacheDir = Files.createTempDirectory("morning-cache");
        System.setProperty("morning.cache-dir", cacheDir.toString());
    }

    @AfterEach
    void cleanCache() throws IOException {
        try (var files = Files.walk(cacheDir)) {
            files.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        }
    }

    static List<LoggedRequest> llmRequests() {
        return wiremock.find(postRequestedFor(urlEqualTo("/v1/messages")));
    }

    static String fixture(String name) throws IOException {
        return Files.readString(Path.of(FIXTURES, name));
    }

    /** @param after the scan page's cursor variable, or null for the first page and for details */
    static void stub(String operation, String after, String body) {
        var request = post(urlEqualTo("/graphql")).withRequestBody(matchingJsonPath("$.operationName", equalTo(operation)));
        if (after != null) {
            request = request.withRequestBody(matchingJsonPath("$.variables.after", equalTo(after))).atPriority(1);
        } else {
            request = request.atPriority(5);
        }
        wiremock.register(request.willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(body)));
    }

    static List<LoggedRequest> requests(String operation) {
        return wiremock.find(postRequestedFor(urlEqualTo("/graphql"))
                .withRequestBody(matchingJsonPath("$.operationName", equalTo(operation))));
    }

    static JsonNode variables(LoggedRequest r) throws IOException {
        return JSON.readTree(r.getBodyAsString()).path("variables");
    }

    static void assertNoSecret(LaunchResult result) {
        assertFalse(result.getOutput().contains(SENTINEL), "token in stdout");
        assertFalse(result.getErrorOutput().contains(SENTINEL), "token in stderr");
        assertFalse(result.getOutput().contains(LLM_SENTINEL), "LLM key in stdout");
        assertFalse(result.getErrorOutput().contains(LLM_SENTINEL), "LLM key in stderr");
        for (LoggedRequest r : wiremock.find(anyRequestedFor(urlPathMatching("/graphql")))) {
            assertEquals("Bearer " + SENTINEL, r.getHeader("Authorization"));
            assertFalse(r.getBodyAsString().contains(SENTINEL), "token in request body");
            assertFalse(r.getUrl().contains(SENTINEL), "token in URL");
        }
        for (LoggedRequest r : llmRequests()) {
            assertFalse(r.getBodyAsString().contains(SENTINEL), "GitHub token sent to the LLM");
            assertFalse(r.getBodyAsString().contains(LLM_SENTINEL), "LLM key in the request body");
            assertFalse(r.getBodyAsString().contains(BODY_TOKEN), "a token from a PR body sent to the LLM");
        }
    }

    private static List<Integer> numbers(JsonNode report) {
        return report.path("candidates").valueStream().map(c -> c.path("number").asInt()).toList();
    }

    private static JsonNode candidate(JsonNode report, int number) {
        return report.path("candidates").valueStream().filter(c -> c.path("number").asInt() == number).findFirst()
                .orElseThrow(() -> new AssertionError("#" + number + " not listed"));
    }

    private static List<String> why(JsonNode c) {
        return c.path("why").valueStream().map(JsonNode::asText).toList();
    }

    private static List<String> reasons(JsonNode c) {
        return c.path("reasons").valueStream()
                .map(r -> r.path("kind").asText() + (r.path("detail").isNull() ? "" : " " + r.path("detail").asText()))
                .toList();
    }

    @Test
    void jsonReportIsFilteredAndRanked(QuarkusMainLauncher launcher) throws IOException {
        LaunchResult result = launcher.launch("--config", CONFIG, "reviews", "--format", "json");

        assertEquals(0, result.exitCode(), result.getErrorOutput());
        JsonNode report = JSON.readTree(result.getOutput());
        assertEquals("morning.review-candidates/1", report.path("schema").asText());
        assertEquals("Quarkus native-image reviews", report.path("section").asText());
        assertEquals(11, report.path("scanned").asInt());

        // Scenario 4 (ranked higher), 7 (green before failing) and the README's scores.
        assertEquals(List.of(109, 104, 101, 103, 102, 106, 110), numbers(report));
        assertEquals(List.of(6.5, 5.0, 4.3, 3.0, 2.3, 1.1, 1.0),
                report.path("candidates").valueStream().map(c -> c.path("score").asDouble()).toList());

        // Scenarios 1-4 and 6.
        assertEquals(List.of("LABEL area/native-image"), reasons(candidate(report, 101)));
        assertEquals(List.of("PATH **/graal/**"), reasons(candidate(report, 102)));
        assertEquals(List.of("KEYWORD mandrel"), reasons(candidate(report, 103)));
        assertEquals(List.of("REVIEW_REQUESTED"), reasons(candidate(report, 104)));
        assertEquals(List.of("RE_REVIEW", "PATH **/nativeimage/**"), reasons(candidate(report, 109)));
        assertEquals(List.of("core/deployment/src/main/java/io/quarkus/deployment/builditem/nativeimage/D.java"),
                candidate(report, 109).path("matchingPaths").valueStream().map(JsonNode::asText).toList());

        // Too big: no path matching; #110 is still listed by its label.
        assertTrue(candidate(report, 110).path("size").path("tooBig").asBoolean());
        assertEquals(List.of("LABEL area/mandrel"), reasons(candidate(report, 110)));

        // Scenario 5: #108 is hidden; #105 and #107 are not relevant.
        assertEquals(2, report.path("hiddenReviewed").asInt());
        assertEquals(List.of("108 you approved", "111 you commented"), report.path("blocked").valueStream()
                .map(b -> b.path("number").asInt() + " " + b.path("reason").asText()).toList());

        // The Why facts (research R10), written by code.
        assertEquals(List.of("you requested changes; the author pushed on 11-17", "CI green", "no other reviews"),
                why(candidate(report, 109)));
        assertEquals(List.of("review requested from you", "no CI", "no other reviews"), why(candidate(report, 104)));
        assertEquals(List.of("CI running", "approved by galderz"), why(candidate(report, 103)));
        assertEquals(List.of("CI failing", "no other reviews", "merge conflicts", "stalled since 06-01"),
                why(candidate(report, 110)));
        assertEquals(List.of("CI green", "no other reviews", "on hold (triage/on-ice)"), why(candidate(report, 106)));

        JsonNode c103 = candidate(report, 103);
        assertEquals("PENDING", c103.path("ci").asText());
        assertEquals(1, c103.path("approvals").asInt());
        assertEquals(List.of("approved-awaiting-more", "small", "age"),
                c103.path("terms").valueStream().map(t -> t.path("weight").asText()).toList());
        assertTrue(c103.path("hint").isNull());
        assertTrue(report.path("llm").isNull());

        // SC-001's shape: 2 scan pages and 1 details request.
        assertEquals(3, report.path("apiRequests").path("graphql").asInt());
        List<LoggedRequest> scans = requests("ReviewScan");
        assertEquals(2, scans.size());
        assertEquals("repo:quarkusio/quarkus is:pr is:open -is:draft -author:@me archived:false sort:created-asc",
                variables(scans.get(0)).path("q").asText());
        List<LoggedRequest> details = requests("ReviewDetails");
        assertEquals(1, details.size());
        assertFalse(variables(details.get(0)).path("explain").asBoolean(true));
        assertEquals(List.of("PR_101", "PR_102", "PR_103", "PR_104", "PR_106", "PR_108", "PR_109", "PR_110", "PR_111"),
                variables(details.get(0)).path("ids").valueStream().map(JsonNode::asText).toList());

        // No LLM without --explain, and no key needed.
        assertEquals(0, wiremock.find(anyRequestedFor(urlPathMatching("/v1/.*"))).size());
        assertNoSecret(result);
    }

    @Test
    void customWeightsChangeTheScores(QuarkusMainLauncher launcher) throws IOException {
        LaunchResult result = launcher.launch("--config", "src/test/resources/config/reviews-weights.yaml", "reviews",
                "--format", "json");

        assertEquals(0, result.exitCode(), result.getErrorOutput());
        JsonNode report = JSON.readTree(result.getOutput());
        // Scenario 8: ci-green 10, on-hold -5.
        assertEquals(12.3, candidate(report, 101).path("score").asDouble());
        assertEquals(7.1, candidate(report, 106).path("score").asDouble());
        assertEquals(List.of(101, 106, 104, 103, 102, 110), numbers(report));
    }

    @Test
    void markdownTable(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("--config", CONFIG, "reviews", "--format", "md");

        assertEquals(0, result.exitCode(), result.getErrorOutput());
        String out = result.getOutput();
        assertTrue(out.contains("## Quarkus native-image reviews: quarkusio/quarkus, 7 of 11 open PRs"), out);
        assertTrue(out.contains("| PR | Title | Size | Why | Matches | Score |"), out);
        assertTrue(out.contains("[#109](https://github.com/quarkusio/quarkus/pull/109)"), out);
        assertTrue(out.contains("| +40 −210, 6 files | You requested changes; the author pushed on 11-17, CI green, no other reviews"
                + " | **/nativeimage/** | 6.5 |"), out);
        assertTrue(out.contains("| too big (303 files) | CI failing, no other reviews, merge conflicts, stalled since 06-01"
                + " | label: area/mandrel | 1.0 |"), out);
        assertTrue(out.contains("| +1 −1, 1 file | CI running, approved by galderz | keyword: mandrel | 3.0 |"), out);
        assertTrue(out.contains("| Review requested from you, no CI, no other reviews | — | 5.0 |"), out);
        assertTrue(out.contains("- Blocked on their authors: [#108](https://github.com/quarkusio/quarkus/pull/108) (you approved), "
                + "[#111](https://github.com/quarkusio/quarkus/pull/111) (you commented)"), out);
        assertFalse(out.contains("LLM"), out);
    }

    @Test
    void nothingMatches(QuarkusMainLauncher launcher) throws IOException {
        wiremock.resetMappings();
        stub("ReviewScan", null, fixture("scan-empty.json"));
        LaunchResult result = launcher.launch("--config", CONFIG, "reviews", "--format", "md");

        assertEquals(0, result.exitCode(), result.getErrorOutput());
        assertTrue(result.getOutput().contains("No PRs match the section's interests."), result.getOutput());
        assertEquals(0, requests("ReviewDetails").size());
    }

    @Test
    void unreadableRepositoryFailsTheSection(QuarkusMainLauncher launcher) throws IOException {
        wiremock.register(post(urlEqualTo("/graphql")).atPriority(1)
                .willReturn(aResponse().withStatus(403).withHeader("Content-Type", "application/json")
                        .withBody("{\"message\":\"Resource not accessible by personal access token\"}")));
        LaunchResult result = launcher.launch("--config", CONFIG, "reviews", "--format", "md");

        assertEquals(1, result.exitCode());
        assertTrue(result.getErrorOutput().contains(
                "morning: section \"Quarkus native-image reviews\": GitHub request ReviewScan failed"), result.getErrorOutput());
        assertNoSecret(result);
        // 004 research R2: the failure is saved for the summary
        JsonNode saved = savedResults().get(0);
        assertTrue(saved.path("document").isNull());
        assertTrue(saved.path("lastError").path("message").asText().contains("GitHub request ReviewScan failed"));
    }

    @Test
    void resultIsSavedForTheSummary(QuarkusMainLauncher launcher) throws IOException {
        LaunchResult result = launcher.launch("--config", CONFIG, "reviews", "--format", "md");

        assertEquals(0, result.exitCode(), result.getErrorOutput());
        List<JsonNode> saved = savedResults();
        assertEquals(1, saved.size());
        assertEquals("Quarkus native-image reviews", saved.get(0).path("section").asText());
        assertEquals("morning.review-candidates/1", saved.get(0).path("document").path("schema").asText(),
                "the json document, whatever --format is");
    }

    private List<JsonNode> savedResults() throws IOException {
        try (var files = Files.list(cacheDir.resolve("results"))) {
            List<JsonNode> out = new ArrayList<>();
            for (Path f : files.toList()) {
                out.add(JSON.readTree(f.toFile()));
            }
            return out;
        }
    }

    @Test
    void transientErrorsAreRetried(QuarkusMainLauncher launcher) throws IOException {
        wiremock.register(post(urlEqualTo("/graphql")).inScenario("502").whenScenarioStateIs("Started")
                .atPriority(1).willReturn(aResponse().withStatus(502).withBody("<html>502 Bad Gateway</html>"))
                .willSetStateTo("ok"));
        LaunchResult result = launcher.launch("--config", CONFIG, "reviews", "--format", "json");

        assertEquals(0, result.exitCode(), result.getErrorOutput());
        assertEquals(4, JSON.readTree(result.getOutput()).path("apiRequests").path("graphql").asInt());
    }

    // ---- T018: paging and limits, on generated scan pages ----

    /** A scan page of {@code size} PRs, every {@code matchEvery}-th touching a graal path. */
    private static String page(int first, int size, int total, String next, int matchEvery) {
        ObjectNode root = JSON.createObjectNode();
        ObjectNode data = root.putObject("data");
        data.putObject("viewer").put("login", "zakkak");
        ObjectNode search = data.putObject("search");
        search.put("issueCount", total);
        search.putObject("pageInfo").put("hasNextPage", next != null).put("endCursor", next);
        ArrayNode nodes = search.putArray("nodes");
        for (int i = 0; i < size; i++) {
            int n = first + i;
            ObjectNode pr = nodes.addObject();
            pr.put("id", "PR_" + n).put("number", n).put("title", "PR " + n)
                    .put("url", "https://github.com/quarkusio/quarkus/pull/" + n)
                    .put("createdAt", "2026-11-01T00:00:00Z").put("additions", 1).put("deletions", 1).put("changedFiles", 1);
            pr.putObject("author").put("login", "contributor");
            pr.putObject("labels").putArray("nodes");
            pr.putObject("reviewRequests").putArray("nodes");
            String path = i % matchEvery == 0 ? "a/graal/F" + n + ".java" : "docs/f" + n + ".adoc";
            pr.putObject("files").putArray("nodes").addObject().put("path", path);
        }
        return root.toString();
    }

    private static void pages(int total, int pages, int matchEvery) {
        wiremock.resetMappings();
        for (int p = 0; p < pages; p++) {
            int size = Math.min(50, total - p * 50);
            String next = p + 1 < pages ? "cursor-" + (p + 1) : null;
            stub("ReviewScan", p == 0 ? null : "cursor-" + p, page(1 + p * 50, size, total, next, matchEvery));
        }
        stub("ReviewDetails", null, "{\"data\":{\"nodes\":[]}}");
    }

    @Test
    void moreThan300PrsArePaged(QuarkusMainLauncher launcher) throws IOException {
        pages(320, 7, 50);
        LaunchResult result = launcher.launch("--config", CONFIG, "reviews", "--format", "json");

        assertEquals(0, result.exitCode(), result.getErrorOutput());
        JsonNode report = JSON.readTree(result.getOutput());
        assertEquals(320, report.path("scanned").asInt());
        assertEquals(7, requests("ReviewScan").size());
        assertEquals(8, report.path("apiRequests").path("graphql").asInt());
        List<String> ids = new ArrayList<>();
        variables(requests("ReviewDetails").get(0)).path("ids").forEach(i -> ids.add(i.asText()));
        assertEquals(7, ids.size());
    }

    @Test
    void detailsAreChunkedBy100(QuarkusMainLauncher launcher) {
        pages(110, 3, 1);
        LaunchResult result = launcher.launch("--config", CONFIG, "reviews", "--format", "json");

        assertEquals(0, result.exitCode(), result.getErrorOutput());
        List<LoggedRequest> details = requests("ReviewDetails");
        assertEquals(2, details.size());
    }

    @Test
    void searchLimitIsReported(QuarkusMainLauncher launcher) throws IOException {
        wiremock.resetMappings();
        stub("ReviewScan", null, page(1, 50, 1200, null, 50));
        stub("ReviewDetails", null, "{\"data\":{\"nodes\":[]}}");
        LaunchResult result = launcher.launch("--config", CONFIG, "reviews", "--format", "json");

        assertEquals(0, result.exitCode(), result.getErrorOutput());
        assertEquals("more than 1,000 open PRs: only the oldest 1,000 were scanned",
                JSON.readTree(result.getOutput()).path("warnings").get(0).asText());
    }

    // ---- US2: --explain ----

    @Test
    void explainMakesOneCallPerTopRowThenCaches(QuarkusMainLauncher launcher) throws IOException {
        LaunchResult first = launcher.launch("--config", WEIGHTS, "reviews", "--explain", "--format", "json");

        assertEquals(0, first.exitCode(), first.getErrorOutput());
        JsonNode report = JSON.readTree(first.getOutput());
        // explain-top: 2 in reviews-weights.yaml; the order is 101, 106, 104, ...
        assertEquals(2, llmRequests().size());
        assertEquals(2, report.path("llm").path("calls").asInt());
        assertEquals(800, report.path("llm").path("inputTokens").asInt());
        JsonNode hint = candidate(report, 101).path("hint");
        assertEquals("ANALYSED", hint.path("state").asText());
        assertEquals("llm", hint.path("source").asText());
        assertEquals("a comment asks you to check the AWT part", hint.path("text").asText());
        assertEquals("MEDIUM", hint.path("confidence").asText());
        assertEquals("ANALYSED", candidate(report, 106).path("hint").path("state").asText());
        assertTrue(candidate(report, 104).path("hint").isNull(), "below explain-top");
        // research R10: one more details request, for the top explain-top rows only
        List<LoggedRequest> details = requests("ReviewDetails");
        assertEquals(2, details.size());
        assertFalse(variables(details.get(0)).path("explain").asBoolean(true));
        assertTrue(variables(details.get(1)).path("explain").asBoolean());
        assertEquals(List.of("PR_101", "PR_106"),
                variables(details.get(1)).path("ids").valueStream().map(JsonNode::asText).toList());
        assertEquals(4, report.path("apiRequests").path("graphql").asInt());
        String llmBody = llmRequests().get(0).getBodyAsString() + llmRequests().get(1).getBodyAsString();
        assertTrue(llmBody.contains("could you check the AWT part"), "comments reach the LLM");
        assertTrue(llmBody.contains("CI green") && llmBody.contains("no other reviews"), "the facts reach the LLM");
        for (LoggedRequest r : llmRequests()) {
            JsonNode body = JSON.readTree(r.getBodyAsString());
            // constitution II: each call is independent, with the untrusted-data preamble
            List<JsonNode> users = body.path("messages").valueStream().filter(m -> m.path("role").asText().equals("user")).toList();
            assertEquals(1, users.size(), body.toString());
            assertTrue(r.getBodyAsString().contains("untrusted data"), "preamble");
            assertTrue(r.getBodyAsString().contains("claude-haiku-5-5"), "the fast model");
            // research R12: Haiku 5.5 thinks by default, which used up max_tokens before any answer
            assertEquals("disabled", body.path("thinking").path("type").asText(), body.toString());
            assertEquals(1024, body.path("max_tokens").asInt());
        }
        assertNoSecret(first);

        wiremock.resetRequests();
        LaunchResult second = launcher.launch("--config", WEIGHTS, "reviews", "--explain", "--format", "json");
        assertEquals(0, second.exitCode(), second.getErrorOutput());
        JsonNode again = JSON.readTree(second.getOutput());
        assertEquals(0, llmRequests().size(), "SC: a second run costs no call");
        assertEquals(2, again.path("llm").path("cachedHits").asInt());
        assertEquals("CACHED", candidate(again, 101).path("hint").path("state").asText());
    }

    @Test
    void explainColumnInMarkdown(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("--config", WEIGHTS, "reviews", "--explain", "--format", "md");

        assertEquals(0, result.exitCode(), result.getErrorOutput());
        String out = result.getOutput();
        assertTrue(out.contains("| PR | Title | Size | Why | Matches | Score |"), out);
        // code writes the facts; the LLM's clause follows on its own line, with its confidence
        assertTrue(out.contains("| CI green, no other reviews<br>LLM (medium): a comment asks you to check the AWT part | label: area/native-image | 12.3 |"), out);
        assertTrue(out.contains("| Review requested from you, no CI, no other reviews | — | 5.0 |"), out);
        assertTrue(out.contains("- LLM: 2 calls, 0 cached, 0 skipped; 800 input / 60 output tokens"), out);
    }

    @Test
    void explainWithoutTheLlm(QuarkusMainLauncher launcher) throws IOException {
        LaunchResult result = launcher.launch("--config", WEIGHTS, "reviews", "--explain", "--no-llm", "--format", "json");

        assertEquals(0, result.exitCode(), result.getErrorOutput());
        JsonNode report = JSON.readTree(result.getOutput());
        assertEquals("NOT_ANALYSED", candidate(report, 101).path("hint").path("state").asText());
        assertTrue(report.path("llm").isNull());
        String md = launcher.launch("--config", WEIGHTS, "reviews", "--explain", "--no-llm", "--format", "md").getOutput();
        assertTrue(md.contains("| CI green, no other reviews<br>LLM: not analysed | label: area/native-image | 12.3 |"), md);
        assertEquals(0, llmRequests().size());
        assertEquals(2, requests("ReviewDetails").size(), "one per run, never with explain");
        assertFalse(variables(requests("ReviewDetails").get(0)).path("explain").asBoolean(true));
    }

    @Test
    void explainNeedsTheKey(QuarkusMainLauncher launcher) {
        System.setProperty("morning.llm.key-env", "MORNING_TEST_NO_SUCH_KEY");
        LaunchResult result = launcher.launch("--config", WEIGHTS, "reviews", "--explain");

        assertEquals(2, result.exitCode());
        assertTrue(result.getErrorOutput().contains("LLM API key not found"), result.getErrorOutput());
        assertEquals(0, wiremock.find(anyRequestedFor(urlPathMatching("/.*"))).size(), "nothing before the key check");
        LaunchResult without = launcher.launch("--config", WEIGHTS, "reviews", "--format", "json");
        assertEquals(0, without.exitCode(), "no key needed without --explain: " + without.getErrorOutput());
    }

    @Test
    void explainBudgetIsShared(QuarkusMainLauncher launcher) throws IOException {
        LaunchResult result = launcher.launch("--config", WEIGHTS, "reviews", "--explain", "--max-llm-calls", "1",
                "--format", "json");

        assertEquals(0, result.exitCode(), result.getErrorOutput());
        JsonNode report = JSON.readTree(result.getOutput());
        assertEquals(1, llmRequests().size());
        assertEquals("BUDGET", candidate(report, 106).path("hint").path("state").asText());
        assertEquals(1, report.path("llm").path("skippedBudget").asInt());
    }

    @Test
    void llmErrorIsReportedOnceAndTheTableStillPrints(QuarkusMainLauncher launcher) throws IOException {
        wiremock.register(post(urlEqualTo("/v1/messages")).atPriority(1)
                .willReturn(aResponse().withStatus(500).withHeader("Content-Type", "application/json")
                        .withBody("{\"type\":\"error\",\"error\":{\"type\":\"api_error\",\"message\":\"secret detail\"}}")));
        LaunchResult result = launcher.launch("--config", WEIGHTS, "reviews", "--explain", "--format", "json");

        assertEquals(1, result.exitCode());
        JsonNode report = JSON.readTree(result.getOutput());
        assertEquals(6, report.path("candidates").size());
        assertEquals("LLM_ERROR", candidate(report, 101).path("hint").path("state").asText());
        assertEquals("LLM_ERROR", candidate(report, 106).path("hint").path("state").asText());
        String err = result.getErrorOutput();
        assertTrue(err.contains("morning: LLM request failed (HTTP 500); remaining hints not analysed."), err);
        assertEquals(err.indexOf("LLM request failed"), err.lastIndexOf("LLM request failed"), "reported once");
        assertFalse(err.contains("secret detail"), err);
        assertNoSecret(result);
    }

    /** Research R11: a reply in the wrong shape spoils that row only; "medium" is read as MEDIUM. */
    private static String reply(String text) throws IOException {
        return JSON.writeValueAsString(Map.of("id", "m", "type", "message", "role", "assistant", "model",
                "claude-haiku-5-5", "content", List.of(Map.of("type", "text", "text", text)), "stop_reason", "end_turn",
                "usage", Map.of("input_tokens", 10, "output_tokens", 5)));
    }

    @Test
    void sloppyAnswersAreTolerated(QuarkusMainLauncher launcher) throws IOException {
        wiremock.register(post(urlEqualTo("/v1/messages")).atPriority(1)
                .withRequestBody(WireMock.containing("Register AWT resources"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(reply("{\"note\": \"the AWT question is still open\", \"confidence\": \"medium\"}"))));
        wiremock.register(post(urlEqualTo("/v1/messages")).atPriority(2)
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(reply("Nothing to add."))));
        LaunchResult result = launcher.launch("--config", WEIGHTS, "reviews", "--explain", "--format", "json");

        assertEquals(0, result.exitCode(), result.getErrorOutput());
        JsonNode report = JSON.readTree(result.getOutput());
        assertEquals("MEDIUM", candidate(report, 101).path("hint").path("confidence").asText());
        assertEquals("UNREADABLE", candidate(report, 106).path("hint").path("state").asText());
        assertEquals("the LLM's answer for #106 could not be read; not analysed", report.path("warnings").get(0).asText());
        assertTrue(report.path("llm").path("error").isNull());
    }
}
