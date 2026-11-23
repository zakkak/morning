package net.zakkak.morning.github.actions;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import org.kohsuke.github.connector.GitHubConnector;
import org.kohsuke.github.connector.GitHubConnectorRequest;
import org.kohsuke.github.connector.GitHubConnectorResponse;

/**
 * Wraps hub4j's HTTP connector to count requests ({@code apiRequests.rest}) and to retry the
 * transient 502/503/504 that the jobs endpoint sometimes returns (research R1): up to 2 retries,
 * backing off 1 s, then 2 s.
 */
final class CountingConnector implements GitHubConnector {

    private static final int RETRIES = 2;

    private final GitHubConnector delegate;
    private final Duration backoff;
    private final AtomicInteger requests = new AtomicInteger();

    CountingConnector(GitHubConnector delegate, Duration backoff) {
        this.delegate = delegate;
        this.backoff = backoff;
    }

    @Override
    public GitHubConnectorResponse send(GitHubConnectorRequest request) throws IOException {
        for (int attempt = 0;; attempt++) {
            requests.incrementAndGet();
            GitHubConnectorResponse response = delegate.send(request);
            int code = response.statusCode();
            if (attempt >= RETRIES || (code != 502 && code != 503 && code != 504)) {
                return response;
            }
            response.close();
            try {
                Thread.sleep(backoff.multipliedBy(attempt + 1));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("interrupted while retrying " + request.url(), e);
            }
        }
    }

    int requests() {
        return requests.get();
    }
}
