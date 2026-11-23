package net.zakkak.morning.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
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

import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainLauncher;
import io.quarkus.test.junit.main.QuarkusMainTest;
import net.zakkak.morning.ci.CiFixtures;

/**
 * End-to-end {@code morning ci} against WireMock fixtures (src/test/resources/fixtures/ci-status).
 * Spec 002 US1 scenarios and edge cases; US2 and US3 extend it.
 */
@QuarkusMainTest
class CiCommandTest {

    private static final String SENTINEL = "morning-test-sentinel-token";
    static final String CONFIG = "src/test/resources/config/ci-e2e.yaml";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final List<String> PROPERTIES = List.of("morning.github.api-url", "morning.github.graphql-url",
            "morning.cache-dir", "morning.clock.fixed", "morning.github.retry-backoff");

    static WireMockServer server;
    static WireMock wiremock;
    static CiFixtures fixtures;
    Path cacheDir;

    @BeforeAll
    static void startGitHub() {
        server = new WireMockServer(options().bindAddress("127.0.0.1").dynamicPort());
        server.start();
        wiremock = new WireMock("127.0.0.1", server.port());
        fixtures = new CiFixtures(wiremock, server.baseUrl());
        System.setProperty("morning.github.api-url", server.baseUrl());
        System.setProperty("morning.github.graphql-url", server.baseUrl() + "/graphql");
        System.setProperty("morning.clock.fixed", "2026-11-16T08:00:00Z");
        System.setProperty("morning.github.retry-backoff", "10ms");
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
        fixtures.stubRest();
        fixtures.stubGraphql();
        cacheDir = Files.createTempDirectory("morning-cache");
        System.setProperty("morning.cache-dir", cacheDir.toString());
    }

    @AfterEach
    void cleanCache() throws IOException {
        try (var files = Files.walk(cacheDir)) {
            files.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        }
    }

    static JsonNode documents(String output, int index) throws IOException {
        List<JsonNode> docs = new ArrayList<>();
        try (var parser = JSON.createParser(output)) {
            JSON.readValues(parser, JsonNode.class).forEachRemaining(docs::add);
        }
        return docs.get(index);
    }

    private static List<String> rows(JsonNode section) {
        List<String> out = new ArrayList<>();
        for (JsonNode g : section.path("groups")) {
            for (JsonNode f : g.path("failures")) {
                List<String> jobs = f.path("jobs").valueStream().map(j -> j.path("name").asText()
                        .replace("Q main G 25 latest / ", "")).toList();
                out.add(g.path("branch").asText() + " " + jobs + " " + f.path("novelty").asText());
            }
        }
        return out;
    }

    private static void assertNoSecret(LaunchResult result) {
        assertFalse(result.getOutput().contains(SENTINEL), "token in stdout");
        assertFalse(result.getErrorOutput().contains(SENTINEL), "token in stderr");
    }

    @Test
    void us1FailedJobsAndNovelty(QuarkusMainLauncher launcher) throws IOException {
        LaunchResult result = launcher.launch("--config", CONFIG, "ci", "--no-llm", "--format", "json");

        assertEquals(1, result.exitCode(), "the Missing section fails: " + result.getErrorOutput());
        JsonNode mandrel = documents(result.getOutput(), 0);
        assertEquals("morning.ci-status/1", mandrel.path("schema").asText());
        assertEquals("Mandrel CI", mandrel.path("section").asText());
        assertEquals("2026-11-15T08:00:00Z", mandrel.path("window").path("from").asText(), "no state: 24h");
        // Scenarios 1-3, collapsed siblings, fork (scenario 5), skipped push and in-progress runs ignored
        assertEquals(List.of(
                "default [Q IT Main] SEEN_BEFORE",
                "default [Q IT Misc] SEEN_BEFORE_DIFFERENT",
                "default [Q Mandrel IT] NEW",
                "default [Q IT Main 2, Q IT Main 3] NEW",
                "default [Native build cleanup] NEW",
                "mandrel/25.0 [Q 25.0 / Q IT Main] NEW"), rows(mandrel));
        JsonNode nightly = mandrel.path("groups").get(0);
        assertEquals(501, nightly.path("run").path("number").asInt());
        assertEquals(1000, nightly.path("previousRun").path("id").asInt());
        assertEquals(1, nightly.path("cancelledJobs").asInt());
        assertFalse(nightly.path("failures").get(4).has("signature"), "expired log");
        assertEquals("LOG_UNAVAILABLE", nightly.path("failures").get(4).path("rootCause").path("state").asText(),
                "no LLM, but no log either");
        assertEquals("NOT_ANALYSED", nightly.path("failures").get(0).path("rootCause").path("state").asText());
        // footers
        assertEquals(List.of("Repo Sync"), mandrel.path("green").valueStream().map(g -> g.path("workflow").asText()).toList());
        assertEquals("Bi-weekly CI", mandrel.path("cancelled").get(0).path("workflow").asText());
        assertEquals(0, mandrel.path("cancelled").get(0).path("cancelledJobs").asInt(), "whole run cancelled");
        assertTrue(mandrel.path("apiRequests").path("rest").asInt() > 0);

        // Scenario 4: the same signature on two branches and in two sections
        JsonNode branch = documents(result.getOutput(), 1);
        assertEquals("Mandrel 25.0", branch.path("section").asText());
        assertEquals(List.of("mandrel/25.0 [Q 25.0 / Q IT Main] NEW"), rows(branch), "scenario 6: branch and event filters");
        assertEquals(nightly.path("failures").get(0).path("signature").asText(),
                branch.path("groups").get(0).path("failures").get(0).path("signature").asText());

        // A repository the token cannot read fails only its own section
        assertTrue(result.getErrorOutput().contains("morning: section \"Missing\": cannot list workflow runs of nope/missing"),
                result.getErrorOutput());
        assertNoSecret(result);
    }

    private static List<String> tracked(JsonNode failure) {
        List<String> out = new ArrayList<>();
        for (JsonNode t : failure.path("tracked")) {
            out.add(t.path("issue").path("ref").asText());
            for (JsonNode k : t.path("knownIssues")) {
                out.add("  " + k.path("ref").asText() + " " + k.path("status").asText());
            }
        }
        return out;
    }

    @Test
    void us2TrackedAndKnownIssues(QuarkusMainLauncher launcher) throws IOException {
        LaunchResult result = launcher.launch("--config", CONFIG, "ci", "--no-llm", "--format", "json");
        JsonNode mandrel = documents(result.getOutput(), 0);
        JsonNode nightly = mandrel.path("groups").get(0).path("failures");
        List<String> issue898 = List.of("graalvm/mandrel#898",
                "  quarkusio/quarkus#58136 FIX_IN_PROGRESS",
                "  graalvm/mandrel#454 FIXED",
                "  oracle/graal#12345 BEING_WORKED_ON",
                "  quarkusio/quarkus#58200 CLOSED_NOT_PLANNED",
                "  quarkusio/quarkus#58201 PR_MERGED");
        assertEquals(issue898, tracked(nightly.get(0)), "Q IT Main: issue-number with repo from issue-repo");
        assertEquals(issue898, tracked(nightly.get(1)));
        assertEquals(List.of("Karm/mandrel-integration-tests#366",
                "  Karm/mandrel-integration-tests#461 PR_OPEN",
                "  Karm/mandrel-integration-tests#470 NEEDS_OWNER"), tracked(nightly.get(2)), "Q Mandrel IT: the fixed IT repo");
        assertEquals(List.of(), tracked(nightly.get(4)), "Native build cleanup matches no entry");
        assertEquals("quarkusio/quarkus#58138", nightly.get(0).path("tracked").get(0).path("knownIssues").get(0)
                .path("linkedPrs").get(0).path("ref").asText());
        // keys found in neither log: the 25.0 run has no inputs job and its own log has no keys
        assertEquals(List.of(), tracked(mandrel.path("groups").get(1).path("failures").get(0)));
        // strategy none: the second section has no tracking
        assertEquals(List.of(), tracked(documents(result.getOutput(), 1).path("groups").get(0).path("failures").get(0)));
        // SC-002: one request of each kind for the section, however many references
        assertEquals(2, mandrel.path("apiRequests").path("graphql").asInt());
        assertEquals(0, documents(result.getOutput(), 1).path("apiRequests").path("graphql").asInt());
        assertEquals(List.of(), mandrel.path("warnings").valueStream().map(JsonNode::asText).toList());
    }

    @Test
    void us2ColumnsInMarkdown(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("--config", CONFIG, "ci", "--no-llm", "--format", "md", "--section", "Mandrel CI");
        String out = result.getOutput();
        assertTrue(out.contains("| [graalvm/mandrel#898](https://github.com/graalvm/mandrel/issues/898)<br>"
                + "[quarkusio/quarkus#58136](https://github.com/quarkusio/quarkus/issues/58136)<br>"), out);
        assertTrue(out.contains("| <br>Fix in progress<br>Fixed<br>Being worked on<br>Closed (not planned)<br>PR merged |"), out);
        assertTrue(out.contains("| none |  | log unavailable |"), out);
    }

    @Test
    void stateIsSavedOnSuccessAndNotWithSince(QuarkusMainLauncher launcher) throws IOException {
        LaunchResult withSince = launcher.launch("--config", CONFIG, "ci", "--no-llm", "--since", "3d", "--format", "json",
                "--section", "Mandrel CI");
        assertEquals(0, withSince.exitCode(), withSince.getErrorOutput());
        assertEquals("2026-11-13T08:00:00Z", documents(withSince.getOutput(), 0).path("window").path("from").asText());
        assertFalse(Files.exists(cacheDir.resolve("state.json")), "--since neither reads nor writes the state");

        LaunchResult plain = launcher.launch("--config", CONFIG, "ci", "--no-llm", "--format", "json");
        assertEquals(1, plain.exitCode());
        String state = Files.readString(cacheDir.resolve("state.json"));
        assertTrue(state.contains("\"Mandrel CI\" : \"2026-11-16T08:00:00Z\""), state);
        assertFalse(state.contains("Missing"), "failed sections keep their old state");

        // the next run starts where the last one ended: nothing new since 08:00
        LaunchResult next = launcher.launch("--config", CONFIG, "ci", "--no-llm", "--format", "md", "--section", "Mandrel CI");
        assertEquals(0, next.exitCode(), next.getErrorOutput());
        assertTrue(next.getOutput().contains("No failed jobs since 2026-11-16 08:00 UTC."), next.getOutput());
    }

    @Test
    void workflowsFilterMatchesNamesAndPaths(QuarkusMainLauncher launcher) throws IOException {
        LaunchResult result = launcher.launch("--config", "src/test/resources/config/ci-only-mandrel.yaml", "ci", "--no-llm",
                "--format", "json");
        assertEquals(0, result.exitCode(), result.getErrorOutput());
        JsonNode doc = documents(result.getOutput(), 0);
        assertEquals(2, doc.path("groups").size());
        assertEquals(".github/workflows/nightly.yml", doc.path("groups").get(0).path("workflowPath").asText());
        assertEquals(List.of("Repo Sync"), doc.path("green").valueStream().map(g -> g.path("workflow").asText()).toList());
        assertEquals(0, doc.path("cancelled").size(), "Bi-weekly is filtered out");
    }

    @Test
    void markdownHasLinksAndFooters(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("--config", CONFIG, "ci", "--no-llm", "--format", "md", "--section", "Mandrel CI");
        assertEquals(0, result.exitCode(), result.getErrorOutput());
        String out = result.getOutput();
        assertTrue(out.startsWith("## Mandrel CI: graalvm/mandrel, runs since 2026-11-15 08:00 UTC"), out);
        assertTrue(out.contains("| [Nightly CI / default / #501](https://github.com/graalvm/mandrel/actions/runs/1001) | schedule |"), out);
        assertTrue(out.contains("[Q main G 25 latest / Q IT Main 2](https://github.com/graalvm/mandrel/actions/runs/1001/job/10018)<br>"
                + "[Q main G 25 latest / Q IT Main 3]"), out);
        assertTrue(out.contains("| seen before, different failure |"), out);
        assertTrue(out.contains("| log unavailable |"), out);
        assertTrue(out.contains("- All green: Repo Sync (default)"), out);
        assertTrue(out.contains("- Cancelled: Bi-weekly CI (default, run cancelled)"), out);
        assertFalse(out.contains("LLM:"), "no LLM line with --no-llm");
    }

    @Test
    void ttyTableWraps(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("--config", CONFIG, "ci", "--no-llm", "--format", "tty", "--width", "120",
                "--section", "Mandrel CI");
        assertEquals(0, result.exitCode(), result.getErrorOutput());
        for (String line : result.getOutput().lines().toList()) {
            assertTrue(line.codePointCount(0, line.length()) <= 120, line);
        }
        assertTrue(result.getOutput().contains("┌"), result.getOutput());
    }

    @Test
    void badSinceIsAUsageErrorBeforeAnyRequest(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("--config", CONFIG, "ci", "--no-llm", "--since", "yesterday");
        assertEquals(2, result.exitCode());
        assertTrue(result.getErrorOutput().contains("morning: --since: cannot parse \"yesterday\""), result.getErrorOutput());
        assertEquals(0, wiremock.find(anyRequestedFor(anyUrl())).size());
    }

    @Test
    void cachedExcerptsAreReusedAndRefreshIgnoresThem(QuarkusMainLauncher launcher) {
        launcher.launch("--config", CONFIG, "ci", "--no-llm", "--format", "json", "--section", "Mandrel CI", "--since", "24h");
        wiremock.resetRequests();
        launcher.launch("--config", CONFIG, "ci", "--no-llm", "--format", "json", "--section", "Mandrel CI", "--since", "24h");
        assertEquals(0, server.findAll(getRequestedFor(urlPathEqualTo(CiFixtures.REPO + "/actions/jobs/10012/logs"))).size());
        wiremock.resetRequests();
        launcher.launch("--config", CONFIG, "ci", "--no-llm", "--refresh", "--format", "json", "--section", "Mandrel CI", "--since", "24h");
        assertEquals(1, server.findAll(getRequestedFor(urlPathEqualTo(CiFixtures.REPO + "/actions/jobs/10012/logs"))).size());
    }
}
