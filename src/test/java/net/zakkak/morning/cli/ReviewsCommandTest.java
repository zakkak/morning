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

import org.junit.jupiter.api.AfterAll;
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
            "morning.github.retry-backoff");

    static WireMockServer server;
    static WireMock wiremock;

    @BeforeAll
    static void startGitHub() {
        server = new WireMockServer(options().bindAddress("127.0.0.1").dynamicPort());
        server.start();
        wiremock = new WireMock("127.0.0.1", server.port());
        System.setProperty("morning.github.graphql-url", server.baseUrl() + "/graphql");
        System.setProperty("morning.clock.fixed", "2026-11-24T08:00:00Z");
        System.setProperty("morning.github.retry-backoff", "0s");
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
        for (LoggedRequest r : wiremock.find(anyRequestedFor(urlPathMatching("/graphql")))) {
            assertEquals("Bearer " + SENTINEL, r.getHeader("Authorization"));
            assertFalse(r.getBodyAsString().contains(SENTINEL), "token in request body");
            assertFalse(r.getUrl().contains(SENTINEL), "token in URL");
        }
    }

    private static List<Integer> numbers(JsonNode report) {
        return report.path("candidates").valueStream().map(c -> c.path("number").asInt()).toList();
    }

    private static JsonNode candidate(JsonNode report, int number) {
        return report.path("candidates").valueStream().filter(c -> c.path("number").asInt() == number).findFirst()
                .orElseThrow(() -> new AssertionError("#" + number + " not listed"));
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
        assertEquals(10, report.path("scanned").asInt());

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
        assertEquals(1, report.path("hiddenReviewed").asInt());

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
        assertFalse(variables(details.get(0)).path("withBody").asBoolean(true));
        assertEquals(List.of("PR_101", "PR_102", "PR_103", "PR_104", "PR_106", "PR_108", "PR_109", "PR_110"),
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
        assertTrue(out.contains("## Quarkus native-image reviews: quarkusio/quarkus, 7 of 10 open PRs"), out);
        assertTrue(out.contains("| PR | Title | Why | Size | CI | Approvals | Score |"), out);
        assertTrue(out.contains("[#109](https://github.com/quarkusio/quarkus/pull/109)"), out);
        assertTrue(out.contains("re-review<br>**/nativeimage/**"), out);
        assertTrue(out.contains("| +40 −210, 6 files | green | changes requested | 6.5 |"), out);
        assertTrue(out.contains("| too big (303 files) | failing | — | 1.0 |"), out);
        assertTrue(out.contains("| keyword: mandrel | +1 −1, 1 file | pending | 1 approval | 3.0 |"), out);
        assertTrue(out.contains("- Hidden: 1 PR whose latest commit you already reviewed"), out);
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
    void unreadableRepositoryFailsTheSection(QuarkusMainLauncher launcher) {
        wiremock.register(post(urlEqualTo("/graphql")).atPriority(1)
                .willReturn(aResponse().withStatus(403).withHeader("Content-Type", "application/json")
                        .withBody("{\"message\":\"Resource not accessible by personal access token\"}")));
        LaunchResult result = launcher.launch("--config", CONFIG, "reviews", "--format", "md");

        assertEquals(1, result.exitCode());
        assertTrue(result.getErrorOutput().contains(
                "morning: section \"Quarkus native-image reviews\": GitHub request ReviewScan failed"), result.getErrorOutput());
        assertNoSecret(result);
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
}
