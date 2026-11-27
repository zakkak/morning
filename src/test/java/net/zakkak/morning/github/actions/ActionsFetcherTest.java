package net.zakkak.morning.github.actions;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.stubbing.Scenario;

import net.zakkak.morning.ci.CiFixtures;
import net.zakkak.morning.github.GitHubCredentials;
import net.zakkak.morning.github.GitHubException;

class ActionsFetcherTest {

    private WireMockServer server;
    private WireMock wiremock;
    private ActionsFetcher fetcher;

    @BeforeEach
    void start() {
        server = new WireMockServer(options().bindAddress("127.0.0.1").dynamicPort());
        server.start();
        wiremock = new WireMock("127.0.0.1", server.port());
        new CiFixtures(wiremock, server.baseUrl()).stubRest();
        ActionsClientProducer producer = new ActionsClientProducer();
        producer.url = server.baseUrl();
        producer.backoff = Duration.ofMillis(10);
        fetcher = producer.open(new GitHubCredentials("test-token"));
    }

    @AfterEach
    void stop() {
        server.stop();
    }

    @Test
    void listsRunsAsRecords() {
        List<WorkflowRun> runs = fetcher.runsSince("graalvm/mandrel", Instant.parse("2026-11-15T08:00:00Z"), false);
        assertEquals(8, runs.size());
        WorkflowRun nightly = runs.stream().filter(r -> r.id() == 1001).findFirst().orElseThrow();
        assertEquals(100, nightly.workflowId());
        assertEquals("Nightly CI", nightly.workflowName());
        assertEquals("default", nightly.branch());
        assertEquals("schedule", nightly.event());
        assertEquals("failure", nightly.conclusion());
        assertEquals("graalvm/mandrel", nightly.headRepo());
        assertEquals(501, nightly.number());
        assertEquals(Instant.parse("2026-11-16T02:40:00Z"), nightly.updatedAt());
        assertEquals(null, nightly.workflowPath());
        assertEquals("zakkak/mandrel", runs.stream().filter(r -> r.id() == 1006).findFirst().orElseThrow().headRepo());
        assertTrue(runs.stream().anyMatch(r -> r.id() == 1007 && !r.completed()));
        server.verify(getRequestedFor(urlPathEqualTo(CiFixtures.REPO + "/actions/runs"))
                .withQueryParam("created", WireMock.equalTo(">=2026-11-15")));
    }

    @Test
    void resolvesWorkflowPathsOncePerWorkflow() {
        List<WorkflowRun> runs = fetcher.runsSince("graalvm/mandrel", Instant.parse("2026-11-15T08:00:00Z"), true);
        assertEquals(".github/workflows/nightly.yml", runs.stream().filter(r -> r.id() == 1001).findFirst().orElseThrow().workflowPath());
        server.verify(1, getRequestedFor(urlPathEqualTo(CiFixtures.REPO + "/actions/workflows/100")));
    }

    @Test
    void jobsAndLogs() {
        fetcher.runsSince("graalvm/mandrel", Instant.parse("2026-11-15T08:00:00Z"), false);
        List<Job> jobs = fetcher.jobs(1001);
        assertEquals(10, jobs.size());
        Job main = jobs.stream().filter(j -> j.id() == 10012).findFirst().orElseThrow();
        assertEquals("Q main G 25 latest / Q IT Main", main.name());
        assertEquals("failure", main.conclusion());
        JobLog log = fetcher.log(10012);
        assertEquals(JobLog.LogStatus.OK, log.status());
        assertTrue(log.text().orElseThrow().contains("AbnormalExitException"));
        assertEquals(JobLog.LogStatus.EXPIRED, fetcher.log(10020).status());
        assertTrue(fetcher.knows(10012));
        assertThrows(IllegalArgumentException.class, () -> fetcher.log(99999));
    }

    @Test
    void jobById() {
        String job = """
                {"id": 777, "run_id": 4242, "name": "Q IT / ubuntu", "status": "completed", "conclusion": "failure",
                 "html_url": "https://github.com/graalvm/mandrel/actions/runs/4242/job/777",
                 "url": "%s/repos/graalvm/mandrel/actions/jobs/777"}""".formatted(server.baseUrl());
        wiremock.register(get(urlPathEqualTo(CiFixtures.REPO + "/actions/jobs/777"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(job)));
        wiremock.register(get(urlPathEqualTo(CiFixtures.REPO + "/actions/jobs/777/logs"))
                .willReturn(aResponse().withBody("Error: boom")));
        wiremock.register(get(urlPathEqualTo(CiFixtures.REPO + "/actions/jobs/778"))
                .willReturn(aResponse().withStatus(404).withBody("{\"message\": \"Not Found\"}")));
        Job j = fetcher.job("graalvm/mandrel", 777).orElseThrow();
        assertEquals(new Job(777, 4242, "Q IT / ubuntu", "failure", "https://github.com/graalvm/mandrel/actions/runs/4242/job/777"), j);
        assertTrue(fetcher.knows(777));
        assertEquals("Error: boom", fetcher.log(777).text().orElseThrow());
        fetcher.job("graalvm/mandrel", 777);
        server.verify(1, getRequestedFor(urlPathEqualTo(CiFixtures.REPO + "/actions/jobs/777")));
        assertTrue(fetcher.job("graalvm/mandrel", 778).isEmpty());
    }

    @Test
    void prFilePatch() {
        String pr = """
                {"number": 7, "url": "%1$s/repos/graalvm/mandrel/pulls/7", "html_url": "https://github.com/graalvm/mandrel/pull/7",
                 "state": "open", "title": "t"}""".formatted(server.baseUrl());
        wiremock.register(get(urlPathEqualTo(CiFixtures.REPO + "/pulls/7"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(pr)));
        wiremock.register(get(urlPathEqualTo(CiFixtures.REPO + "/pulls/7/files"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("""
                        [{"filename": "a/B.java", "patch": "@@ -1 +1 @@\\n-x\\n+y"},
                         {"filename": "logo.png"}]""")));
        assertEquals("@@ -1 +1 @@\n-x\n+y", fetcher.prFilePatch("graalvm/mandrel", 7, "a/B.java").orElseThrow());
        assertTrue(fetcher.prFilePatch("graalvm/mandrel", 7, "logo.png").isEmpty());
        assertTrue(fetcher.prFilePatch("graalvm/mandrel", 7, "missing").isEmpty());
    }

    @Test
    void noHttpStatusShowsTheCause() {
        // hub4j reports code -1 when it reads no status; its message then only repeats the -1.
        wiremock.register(get(urlPathEqualTo(CiFixtures.REPO + "/actions/runs"))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));
        GitHubException e = assertThrows(GitHubException.class,
                () -> fetcher.runsSince("graalvm/mandrel", Instant.EPOCH, false));
        assertEquals("cannot list workflow runs of graalvm/mandrel: SocketException: Connection reset", e.getMessage());
    }

    @Test
    void httpErrorsShowTheStatus() {
        wiremock.register(get(urlPathEqualTo(CiFixtures.REPO + "/actions/runs"))
                .willReturn(aResponse().withStatus(500).withBody("{\"message\": \"boom\"}")));
        GitHubException e = assertThrows(GitHubException.class,
                () -> fetcher.runsSince("graalvm/mandrel", Instant.EPOCH, false));
        assertTrue(e.getMessage().endsWith(": HTTP 500"), e.getMessage());
    }

    @Test
    void branchPagesAreLazy() {
        Iterator<List<WorkflowRun>> pages = fetcher.completedRunPages("graalvm/mandrel", "default", false);
        assertTrue(pages.hasNext());
        assertEquals(List.of(1002L, 1003L, 1005L, 1001L, 1000L, 999L), pages.next().stream().map(WorkflowRun::id).toList());
        server.verify(getRequestedFor(urlPathEqualTo(CiFixtures.REPO + "/actions/runs"))
                .withQueryParam("status", WireMock.equalTo("completed")));
    }

    @Test
    void retries502AndCountsRequests() {
        wiremock.register(get(urlPathEqualTo(CiFixtures.REPO + "/actions/runs/1001/jobs")).inScenario("flaky")
                .whenScenarioStateIs(Scenario.STARTED).willReturn(aResponse().withStatus(502))
                .willSetStateTo("ok"));
        wiremock.register(get(urlPathEqualTo(CiFixtures.REPO + "/actions/runs/1001/jobs")).inScenario("flaky")
                .whenScenarioStateIs("ok").willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(new CiFixtures(wiremock, server.baseUrl()).read("rest/jobs-1001.json"))));
        fetcher.runsSince("graalvm/mandrel", Instant.parse("2026-11-15T08:00:00Z"), false);
        int before = fetcher.requests();
        assertEquals(10, fetcher.jobs(1001).size());
        assertEquals(2, fetcher.requests() - before);
    }

    @Test
    void tokenIsNotForwardedToTheLogHost() {
        WireMockServer logHost = new WireMockServer(options().bindAddress("127.0.0.1").dynamicPort());
        logHost.start();
        try {
            logHost.stubFor(get(urlPathEqualTo("/blob/10012.txt")).willReturn(aResponse().withBody("log text")));
            wiremock.register(get(urlPathEqualTo(CiFixtures.REPO + "/actions/jobs/10012/logs"))
                    .willReturn(aResponse().withStatus(302).withHeader("Location", logHost.baseUrl().replace("127.0.0.1", "localhost") + "/blob/10012.txt")));
            fetcher.runsSince("graalvm/mandrel", Instant.parse("2026-11-15T08:00:00Z"), false);
            fetcher.jobs(1001);
            assertEquals("log text", fetcher.log(10012).text().orElseThrow());
            logHost.verify(getRequestedFor(urlPathEqualTo("/blob/10012.txt")).withoutHeader("Authorization"));
            server.verify(getRequestedFor(urlPathEqualTo(CiFixtures.REPO + "/actions/jobs/10012/logs"))
                    .withHeader("Authorization", WireMock.equalTo("token test-token")));
        } finally {
            logHost.stop();
        }
    }

    @Test
    void unreadableRepositoryIsAGitHubException() {
        GitHubException e = assertThrows(GitHubException.class,
                () -> fetcher.runsSince("nope/missing", Instant.parse("2026-11-15T08:00:00Z"), false));
        assertTrue(e.getMessage().contains("nope/missing"), e.getMessage());
    }
}
