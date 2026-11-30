package net.zakkak.morning.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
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

/**
 * End-to-end: the real CLI against WireMock fixtures (src/test/resources/fixtures/my-prs). Covers
 * spec 001 US1 scenarios 1–4, US3 scenarios 1–4, SC-001, SC-002 and SC-003. US1 runs pass
 * {@code --no-llm}: since US2, {@code prs} needs the LLM key otherwise (research R18).
 */
@QuarkusMainTest
class PrsCommandTest {

    /** Set by surefire (pom.xml) as GITHUB_TOKEN. */
    private static final String SENTINEL = "morning-test-sentinel-token";
    private static final String CONFIG = "src/test/resources/config/e2e.yaml";
    private static final ObjectMapper JSON = new ObjectMapper();

    private static final String URL_PROPERTY = "morning.github.graphql-url";

    private static WireMockServer server;
    private static WireMock wiremock;

    /**
     * A local stand-in for GitHub, bound to localhost on a random port. The URL is passed as a
     * system property: JVM-wide, so the launched app sees it whatever its class loader
     * ({@code @QuarkusMainTest} does not inject test resources).
     */
    @BeforeAll
    static void startGitHub() {
        server = new WireMockServer(options().bindAddress("127.0.0.1").dynamicPort());
        server.start();
        wiremock = new WireMock("127.0.0.1", server.port());
        System.setProperty(URL_PROPERTY, server.baseUrl() + "/graphql");
    }

    @AfterAll
    static void stopGitHub() {
        System.clearProperty(URL_PROPERTY);
        System.clearProperty("morning.cache-dir");
        server.stop();
    }

    /** Every command saves results now (004): never into the real ~/.cache/morning. */
    private Path cacheDir;

    @BeforeEach
    void stubs() throws IOException {
        cacheDir = Files.createTempDirectory("morning-cache");
        System.setProperty("morning.cache-dir", cacheDir.toString());
        wiremock.resetMappings();
        wiremock.resetRequests();
        stub("MyPrs", "search.json");
        stub("PrChecksPage", "checks-page.json");
        stub("AttemptsAndPeers", "attempts-and-peers.json");
        BaseHistoryStubs.register(wiremock, Path.of("src/test/resources/fixtures/my-prs"));
    }

    private void stub(String operation, String fixture) throws IOException {
        wiremock.register(post(urlEqualTo("/graphql"))
                .withRequestBody(matchingJsonPath("$.operationName", equalTo(operation)))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(Files.readString(Path.of("src/test/resources/fixtures/my-prs", fixture)))));
    }

    private int requests() {
        return wiremock.find(postRequestedFor(urlEqualTo("/graphql"))).size();
    }

    private static void assertNoSecret(LaunchResult result) {
        assertFalse(result.getOutput().contains(SENTINEL), "token in stdout");
        assertFalse(result.getErrorOutput().contains(SENTINEL), "token in stderr");
    }

    @Test
    void jsonReportIsSortedAndClassified(QuarkusMainLauncher launcher) throws IOException {
        LaunchResult result = launcher.launch("--no-llm", "--config", CONFIG, "prs", "--format", "json");

        assertEquals(0, result.exitCode(), result.getErrorOutput());
        JsonNode report = JSON.readTree(result.getOutput());
        assertEquals("morning.my-prs/1", report.path("schema").asText());
        assertEquals("Mine", report.path("section").asText());

        // SC-002 / FR-004: groups in order, oldest update first within each group.
        List<Integer> order = report.path("prs").valueStream().map(p -> p.path("number").asInt()).toList();
        assertEquals(List.of(1, 4, 7, 3, 2, 5, 6, 8, 9), order);
        JsonNode prs = report.path("prs");

        // US1 scenario 1: changes requested first, action "address review".
        assertEquals("CHANGES_REQUESTED", prs.get(0).path("group").asText());
        assertEquals("ADDRESS_REVIEW", prs.get(0).path("actions").get(0).asText());

        // US1 scenario 4: earlier attempt passed.
        assertEquals("LIKELY_FLAKY", prs.get(1).path("failures").get(0).path("class").asText());

        // Paging: PR #7's second page adds a failing status; pending on base means not analysed.
        // Rule A: lint also fails on my #8.
        assertEquals(List.of("lint", "ci/page-two"),
                prs.get(2).path("failures").valueStream().map(f -> f.path("check").asText()).toList());
        assertEquals("UNRELATED_FAILS_ON_OTHER_PRS", prs.get(2).path("failures").get(0).path("class").asText());
        assertEquals("also fails on my #8", prs.get(2).path("failures").get(0).path("evidence").asText());
        assertEquals("NOT_ANALYSED", prs.get(2).path("failures").get(1).path("class").asText());

        // US1 scenario 3: passed on the newest base commit with that check.
        assertEquals("CI_FAILURE", prs.get(3).path("group").asText());
        assertEquals("NOT_ANALYSED", prs.get(3).path("failures").get(0).path("class").asText());

        // US1 scenario 2: fails on base too, so not in the CI-failure group.
        assertEquals("OTHER", prs.get(4).path("group").asText());
        assertEquals("UNRELATED_FAILS_ON_BASE", prs.get(4).path("failures").get(0).path("class").asText());
        assertEquals("failed on base a2a2a2a (2026-11-11)", prs.get(4).path("failures").get(0).path("evidence").asText());

        assertEquals("READY_TO_MERGE", prs.get(5).path("actions").get(0).asText());
        assertEquals("UNKNOWN", prs.get(6).path("mergeable").asText());

        // Rules A and B: #8's only failure is shared with #7; its cancelled check is not a failure.
        assertEquals("OTHER", prs.get(7).path("group").asText());
        assertEquals(1, prs.get(7).path("failures").size());
        assertEquals("deploy", prs.get(7).path("cancelled").get(0).asText());
        assertEquals("AWAITING_REVIEW", prs.get(7).path("actions").get(0).asText());

        // Rule C: my only PR in its repo; e2e fails on 2 of 3 other PRs to the same base.
        assertEquals("OTHER", prs.get(8).path("group").asText());
        assertEquals("also fails on 2 of 3 other open PRs that ran it (#100, #101)",
                prs.get(8).path("failures").get(0).path("evidence").asText());

        // Other people's PRs are fetched only for the repo that needs rule C.
        List<LoggedRequest> base = wiremock.find(postRequestedFor(urlEqualTo("/graphql"))
                .withRequestBody(matchingJsonPath("$.operationName", equalTo("AttemptsAndPeers"))));
        assertEquals(List.of("REPO_delta"), JSON.readTree(base.get(0).getBodyAsString()).path("variables")
                .path("repoIds").valueStream().map(JsonNode::asText).toList());

        // SC-001: search, one page, attempts-and-peers, and one per failing PRs' base branch
        // (alpha, beta, delta).
        assertEquals(6, report.path("apiRequests").asInt());
        assertEquals(6, requests());
        for (String ref : List.of("REF_alpha_main", "REF_beta_main", "REF_delta_main")) {
            assertEquals(1, wiremock.find(postRequestedFor(urlEqualTo("/graphql"))
                    .withRequestBody(matchingJsonPath("$.operationName", equalTo("BaseHistory")))
                    .withRequestBody(matchingJsonPath("$.variables.refId", equalTo(ref)))).size(), ref);
        }
        assertNoSecret(result);
    }

    /** A base branch GitHub cannot answer for only skips "fails on base" there, with a note. */
    @Test
    void failedBaseHistoryOnlySkipsThatRule(QuarkusMainLauncher launcher) throws IOException {
        wiremock.register(post(urlEqualTo("/graphql")).atPriority(0)
                .withRequestBody(matchingJsonPath("$.operationName", equalTo("BaseHistory")))
                .withRequestBody(matchingJsonPath("$.variables.refId", equalTo("REF_alpha_main")))
                .willReturn(aResponse().withStatus(504).withBody("<html>Gateway Timeout</html>")));

        LaunchResult result = launcher.launch("--no-llm", "--config", CONFIG, "prs", "--format", "json");

        assertEquals(0, result.exitCode(), result.getErrorOutput());
        JsonNode report = JSON.readTree(result.getOutput());
        JsonNode pr2 = report.path("prs").valueStream().filter(p -> p.path("number").asInt() == 2).findFirst().orElseThrow();
        // #2's build failed on base too (jsonReportIsSortedAndClassified); without the history it is unknown.
        assertEquals("CI_FAILURE", pr2.path("group").asText());
        assertEquals("NOT_ANALYSED", pr2.path("failures").get(0).path("class").asText());
        String note = report.path("warnings").get(0).asText();
        assertTrue(note.startsWith("base branch example-org/alpha main not checked for \"fails on base\": "
                + "GitHub request BaseHistory failed: "), note);
        assertTrue(note.contains("Code=504") && !note.contains("Gateway Timeout</html>"), "status line only: " + note);
        // 2 retries for alpha; beta's history still classifies #3.
        assertEquals(6 + 2, report.path("apiRequests").asInt());
        assertNoSecret(result);
    }

    @Test
    void tokenOnlyTravelsInTheAuthorizationHeader(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("--no-llm", "--config", CONFIG, "prs", "--format", "md");

        assertEquals(0, result.exitCode(), result.getErrorOutput());
        for (LoggedRequest r : wiremock.find(postRequestedFor(urlEqualTo("/graphql")))) {
            assertEquals("Bearer " + SENTINEL, r.getHeader("Authorization"));
            assertFalse(r.getBodyAsString().contains(SENTINEL), "token in request body");
            assertFalse(r.getUrl().contains(SENTINEL), "token in URL");
        }
        assertNoSecret(result);
    }

    @Test
    void markdownTableHasLinksAndFailureLabels(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("--no-llm", "--config", CONFIG, "prs", "--format", "md");

        String out = result.getOutput();
        assertTrue(out.startsWith("## Mine (9 open)"), out);
        assertTrue(out.contains("[example-org/alpha#1](https://github.com/example-org/alpha/pull/1)"), out);
        assertTrue(out.contains("unrelated (fails on base): build"), out);
        assertTrue(out.contains("likely flaky: it"), out);
        assertTrue(out.indexOf("example-org/alpha#1]") < out.indexOf("example-org/beta#4]"), out);
    }

    @Test
    void ttyTableFitsTheWidth(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("--no-llm", "--config", CONFIG, "prs", "--format", "tty", "--width", "100");

        assertEquals(0, result.exitCode(), result.getErrorOutput());
        for (String line : result.getOutput().split("\n")) {
            assertTrue(line.codePointCount(0, line.length()) <= 100, line);
        }
    }

    /** Spec 006 US2: stdout here is not a terminal, so no colour codes in any format (FR-004, FR-005). */
    @Test
    void noColourOutsideATerminal(QuarkusMainLauncher launcher) {
        for (String format : new String[] { "tty", "md" }) {
            LaunchResult result = launcher.launch("--no-llm", "--config", CONFIG, "prs", "--format", format);
            assertEquals(0, result.exitCode(), result.getErrorOutput());
            assertFalse(result.getOutput().contains("\u001b["), format + ": " + result.getOutput());
        }
    }

    @Test
    void globalOptionsWorkBeforeTheSubcommand(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("--no-llm", "--config", CONFIG, "--format", "json", "prs");
        assertEquals(0, result.exitCode(), result.getErrorOutput());
        assertTrue(result.getOutput().contains("\"schema\""), result.getOutput());
    }

    @Test
    void noOpenPrs(QuarkusMainLauncher launcher) throws IOException {
        stub("MyPrs", "search-empty.json");
        LaunchResult result = launcher.launch("--no-llm", "--config", CONFIG, "prs", "--format", "md");

        assertEquals(0, result.exitCode(), result.getErrorOutput());
        assertTrue(result.getOutput().contains("No open PRs"), result.getOutput());
        assertEquals(1, requests(), "no follow-up requests without PRs");
    }

    @Test
    void missingConfigPointsToExamples(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("--no-llm", "--config", "/nonexistent/config.yaml", "prs");

        assertEquals(2, result.exitCode());
        assertTrue(result.getErrorOutput().contains(
                "morning: no configuration found at /nonexistent/config.yaml. See examples/"), result.getErrorOutput());
        assertEquals(0, requests());
    }

    @Test
    void invalidConfigNamesSectionAndFieldBeforeAnyRequest(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("--no-llm", "--config", "src/test/resources/config/missing-repo.yaml", "prs");

        assertEquals(2, result.exitCode());
        assertTrue(result.getErrorOutput().contains("morning: invalid configuration src/test/resources/config/missing-repo.yaml: "
                + "morning.sections[1].repo: must not be null"), result.getErrorOutput());
        assertEquals(0, requests());
    }

    @Test
    void orgFiltersBecomeSearchQualifiers(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("--no-llm", "--config", "src/test/resources/config/e2e-orgs.yaml", "prs",
                "--section", "Mine", "--format", "json");

        assertEquals(0, result.exitCode(), result.getErrorOutput());
        List<LoggedRequest> searches = wiremock.find(postRequestedFor(urlEqualTo("/graphql"))
                .withRequestBody(matchingJsonPath("$.operationName", equalTo("MyPrs"))));
        assertEquals(1, searches.size(), "--section runs only the named section");
        assertTrue(searches.get(0).getBodyAsString().contains("org:example-org -org:other-org"),
                searches.get(0).getBodyAsString());
    }

    @Test
    void unknownSectionIsAUsageError(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("--no-llm", "--config", CONFIG, "prs", "--section", "Nope");

        assertEquals(2, result.exitCode());
        assertTrue(result.getErrorOutput().contains("no section named \"Nope\"; configured: \"Mine\", \"Summary\""),
                result.getErrorOutput());
        assertEquals(0, requests());
    }

    @Test
    void allRunsMyPrsThenTheSummary(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("--config", CONFIG, "--format", "md", "--no-llm");

        assertEquals(0, result.exitCode(), result.getErrorOutput());
        assertFalse(result.getErrorOutput().contains("not supported yet"), result.getErrorOutput());
        String out = result.getOutput();
        assertTrue(out.contains("## Mine (9 open)"), out);
        // 004: the summary comes last, from the result this run just saved
        assertTrue(out.contains("## Summary: from Mine "), out);
        assertTrue(out.indexOf("## Mine") < out.indexOf("## Summary"), out);
        assertTrue(out.contains("| 1 | changes requested |"), out);
    }

    @Test
    void githubErrorFailsTheSectionWithoutLeakingTheToken(QuarkusMainLauncher launcher) {
        wiremock.register(post(urlEqualTo("/graphql")).atPriority(1)
                .willReturn(aResponse().withStatus(401).withHeader("Content-Type", "application/json")
                        .withBody("{\"message\":\"Bad credentials\"}")));
        LaunchResult result = launcher.launch("--no-llm", "--config", CONFIG, "prs", "--format", "md");

        assertEquals(1, result.exitCode());
        assertTrue(result.getErrorOutput().contains("morning: section \"Mine\": GitHub request MyPrs failed"),
                result.getErrorOutput());
        assertNoSecret(result);
    }

    @Test
    void resultsGoToTheConfiguredCacheOnly(QuarkusMainLauncher launcher) throws IOException {
        Path home = Files.createTempDirectory("morning-home");
        String userHome = System.getProperty("user.home");
        System.setProperty("user.home", home.toString());
        try {
            LaunchResult result = launcher.launch("--no-llm", "--config", CONFIG, "prs", "--format", "md");
            assertEquals(0, result.exitCode(), result.getErrorOutput());
        } finally {
            System.setProperty("user.home", userHome);
        }
        try (var files = Files.walk(home)) {
            assertEquals(List.of(home), files.toList(), "nothing written under the home directory");
        }
        try (var files = Files.list(cacheDir.resolve("results"))) {
            List<Path> saved = files.toList();
            assertEquals(1, saved.size());
            assertEquals("morning.my-prs/1", JSON.readTree(saved.get(0).toFile()).path("document").path("schema").asText());
        }
    }
}
