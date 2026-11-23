package net.zakkak.morning.ci;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.matching;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

import com.github.tomakehurst.wiremock.client.MappingBuilder;
import com.github.tomakehurst.wiremock.client.WireMock;

/**
 * Stubs GitHub's REST API with the fixtures in {@code src/test/resources/fixtures/ci-status/rest}
 * (see the README there). Fixture URLs use the placeholder {@code {{request.baseUrl}}}, replaced
 * here with the WireMock URL, so hub4j never follows a link to the real GitHub.
 */
public final class CiFixtures {

    public static final Path DIR = Path.of("src/test/resources/fixtures/ci-status");
    public static final String REPO = "/repos/graalvm/mandrel";

    private final WireMock wiremock;
    private final String baseUrl;

    public CiFixtures(WireMock wiremock, String baseUrl) {
        this.wiremock = wiremock;
        this.baseUrl = baseUrl;
    }

    public String read(String relative) {
        try {
            return Files.readString(DIR.resolve(relative)).replace("{{request.baseUrl}}", baseUrl);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public void json(MappingBuilder request, String fixture) {
        wiremock.register(request.willReturn(aResponse().withHeader("Content-Type", "application/json")
                .withBody(read(fixture))));
    }

    /** The whole REST scenario of the fixtures README. */
    public void stubRest() {
        json(get(urlPathEqualTo("/user")), "rest/user.json");
        json(get(urlPathEqualTo(REPO)), "rest/repo.json");
        json(get(urlPathEqualTo(REPO + "/actions/runs")).withQueryParam("created", matching(">=.*")), "rest/runs-window.json");
        json(get(urlPathEqualTo(REPO + "/actions/runs")).withQueryParam("branch", equalTo("default")),
                "rest/runs-branch-default.json");
        json(get(urlPathEqualTo(REPO + "/actions/runs")).withQueryParam("branch", equalTo("mandrel/25.0")),
                "rest/runs-branch-mandrel-25.0.json");
        for (int wf : new int[] { 100, 200, 300, 400, 500 }) {
            json(get(urlPathEqualTo(REPO + "/actions/workflows/" + wf)), "rest/workflow-" + wf + ".json");
        }
        for (int run : new int[] { 1000, 1001, 1004 }) {
            json(get(urlPathEqualTo(REPO + "/actions/runs/" + run + "/jobs")), "rest/jobs-" + run + ".json");
        }
        try (var logs = Files.list(DIR.resolve("rest/logs"))) {
            logs.forEach(f -> {
                String id = f.getFileName().toString().replace(".txt", "");
                log(Long.parseLong(id), read("rest/logs/" + f.getFileName()));
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        wiremock.register(get(urlPathEqualTo(REPO + "/actions/jobs/10020/logs"))
                .willReturn(aResponse().withStatus(410).withBody("{\"message\":\"Gone\"}")));
    }

    /** The two US2 operations, matched on operationName. */
    public void stubGraphql() {
        json(post(urlEqualTo("/graphql")).withRequestBody(matchingJsonPath("$.operationName", equalTo("TrackingIssues"))),
                "graphql/tracking-issues.json");
        json(post(urlEqualTo("/graphql")).withRequestBody(matchingJsonPath("$.operationName", equalTo("IssueStatus"))),
                "graphql/issue-status.json");
    }

    public void log(long jobId, String text) {
        wiremock.register(get(urlPathEqualTo(REPO + "/actions/jobs/" + jobId + "/logs"))
                .willReturn(aResponse().withHeader("Content-Type", "text/plain").withBody(text)));
    }
}
