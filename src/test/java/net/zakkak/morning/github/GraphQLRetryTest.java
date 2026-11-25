package net.zakkak.morning.github;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.stubbing.Scenario;

import io.smallrye.graphql.client.dynamic.api.DynamicGraphQLClientBuilder;

/** 003 research R2: transient 502/503/504 are retried twice; nothing else is. */
class GraphQLRetryTest {

    private static final String BAD_GATEWAY = "<html><head><title>502 Bad Gateway</title></head></html>";
    private static final String DATA = "{\"data\":{\"viewer\":{\"login\":\"zakkak\"}}}";

    private WireMockServer wm;
    private GraphQLQueries github;

    @BeforeEach
    void start() {
        wm = new WireMockServer(options().dynamicPort());
        wm.start();
        github = new GraphQLQueries(DynamicGraphQLClientBuilder.newBuilder()
                .url("http://localhost:" + wm.port() + "/graphql").build(), Duration.ZERO);
    }

    @AfterEach
    void stop() {
        github.close();
        wm.stop();
    }

    private void respond(String state, String next, int status, String body) {
        wm.stubFor(post(urlEqualTo("/graphql")).inScenario("retry").whenScenarioStateIs(state)
                .willReturn(aResponse().withStatus(status).withHeader("Content-Type",
                        status == 200 ? "application/json" : "text/html").withBody(body))
                .willSetStateTo(next));
    }

    @Test
    void badGatewayThenSuccess() {
        respond(Scenario.STARTED, "ok", 502, BAD_GATEWAY);
        respond("ok", "ok", 200, DATA);
        assertEquals("zakkak", github.execute(Query.MY_PRS, Map.of("q", "x")).path("viewer").path("login").asText());
        assertEquals(2, github.requests());
    }

    @Test
    void givesUpAfterTwoRetries() {
        respond(Scenario.STARTED, Scenario.STARTED, 504, BAD_GATEWAY);
        GitHubException e = assertThrows(GitHubException.class, () -> github.execute(Query.MY_PRS, Map.of("q", "x")));
        assertTrue(e.getMessage().contains("Code=504"), e.getMessage());
        assertEquals(3, github.requests());
    }

    @Test
    void unauthorizedIsNotRetried() {
        respond(Scenario.STARTED, Scenario.STARTED, 401, "{\"message\":\"Bad credentials\"}");
        GitHubException e = assertThrows(GitHubException.class, () -> github.execute(Query.MY_PRS, Map.of("q", "x")));
        assertTrue(e.getMessage().contains("(check the GitHub token)"), e.getMessage());
        assertEquals(1, github.requests());
    }

    @Test
    void graphqlErrorsAreNotRetried() {
        respond(Scenario.STARTED, Scenario.STARTED, 200, "{\"errors\":[{\"message\":\"Something went wrong\"}]}");
        assertThrows(GitHubException.class, () -> github.execute(Query.MY_PRS, Map.of("q", "x")));
        assertEquals(1, github.requests());
    }

    @Test
    void unparsableSuccessIsNotRetried() {
        respond(Scenario.STARTED, Scenario.STARTED, 200, "not json");
        assertThrows(GitHubException.class, () -> github.execute(Query.MY_PRS, Map.of("q", "x")));
        assertEquals(1, github.requests());
    }
}
