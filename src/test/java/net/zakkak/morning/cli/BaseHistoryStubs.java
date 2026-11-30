package net.zakkak.morning.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;

import com.github.tomakehurst.wiremock.client.WireMock;

/**
 * Stubs {@code BaseHistory}, which my-prs sends once per base branch: each
 * {@code base-history-<refId>.json} in a fixture directory answers for its own {@code refId};
 * any other branch gets {@code base: null}, as GitHub answers for a node it cannot see.
 */
final class BaseHistoryStubs {

    private static final String PREFIX = "base-history-";

    private BaseHistoryStubs() {
    }

    static void register(WireMock wiremock, Path fixtures) throws IOException {
        wiremock.register(post(urlEqualTo("/graphql")).atPriority(10)
                .withRequestBody(matchingJsonPath("$.operationName", equalTo("BaseHistory")))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("{\"data\":{\"base\":null}}")));
        try (DirectoryStream<Path> files = Files.newDirectoryStream(fixtures, PREFIX + "*.json")) {
            for (Path file : files) {
                String name = file.getFileName().toString();
                String refId = name.substring(PREFIX.length(), name.length() - ".json".length());
                wiremock.register(post(urlEqualTo("/graphql")).atPriority(1)
                        .withRequestBody(matchingJsonPath("$.operationName", equalTo("BaseHistory")))
                        .withRequestBody(matchingJsonPath("$.variables.refId", equalTo(refId)))
                        .willReturn(aResponse().withHeader("Content-Type", "application/json")
                                .withBody(Files.readString(file))));
            }
        }
    }
}
