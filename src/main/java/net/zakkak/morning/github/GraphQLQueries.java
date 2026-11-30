package net.zakkak.morning.github;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.smallrye.graphql.client.GraphQLError;
import io.smallrye.graphql.client.Response;
import io.smallrye.graphql.client.dynamic.api.DynamicGraphQLClient;

/**
 * Runs the checked-in {@link Query} documents, with values only as variables. The single place
 * that touches {@link DynamicGraphQLClient} besides its producer (ArchUnit-enforced). Counts
 * requests for SC-001. Retries GitHub's transient failures twice (003 research R2, see
 * {@link #isTransient}): every query is read-only, so a retry is safe.
 */
public final class GraphQLQueries implements AutoCloseable {

    private static final ObjectMapper JSON = new ObjectMapper();

    static final int RETRIES = 2;
    private static final Pattern STATUS = Pattern.compile("Code=(\\d{3})");

    private final DynamicGraphQLClient client;
    private final Duration backoff;
    private int requests;

    GraphQLQueries(DynamicGraphQLClient client, Duration backoff) {
        this.client = client;
        this.backoff = backoff;
    }

    /** @return the {@code data} object of the response */
    public JsonNode execute(Query query, Map<String, Object> variables) {
        for (int attempt = 0;; attempt++) {
            try {
                return executeOnce(query, variables);
            } catch (GitHubException e) {
                if (attempt >= RETRIES || !isTransient(e.getCause())) {
                    throw e;
                }
            }
            try {
                Thread.sleep(backoff.multipliedBy(attempt + 1));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new GitHubException("GitHub request " + query.operationName() + " was interrupted", e);
            }
        }
    }

    /**
     * True for an HTTP 502, 503 or 504; for an HTTP 200 whose body is not a GraphQL document
     * (GitHub's "Unicorn!" page for a request that took too long); and for a connection GitHub
     * closed. Never for GraphQL errors or other statuses.
     */
    static boolean isTransient(Throwable cause) {
        for (Throwable t = cause; t != null; t = t.getCause()) {
            String message = String.valueOf(t.getMessage());
            Matcher m = STATUS.matcher(message);
            if (m.find()) {
                String code = m.group(1);
                return code.equals("502") || code.equals("503") || code.equals("504") || code.equals("200");
            }
            if (message.contains("Connection was closed")) {
                return true;
            }
        }
        return false;
    }

    private JsonNode executeOnce(Query query, Map<String, Object> variables) {
        requests++;
        Response response;
        try {
            response = client.executeSync(query.document(), variables, query.operationName());
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            throw new GitHubException("GitHub request " + query.operationName() + " failed: " + brief(cause), cause);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new GitHubException("GitHub request " + query.operationName() + " was interrupted", e);
        } catch (RuntimeException e) {
            throw new GitHubException("GitHub request " + query.operationName() + " failed: " + brief(e), e);
        }
        if (response.hasError()) {
            String messages = response.getErrors().stream().map(GraphQLError::getMessage)
                    .collect(Collectors.joining("; "));
            throw new GitHubException("GitHub request " + query.operationName() + " failed: " + messages);
        }
        if (response.getData() == null) {
            throw new GitHubException("GitHub request " + query.operationName() + " returned no data");
        }
        try {
            return JSON.readTree(response.getData().toString());
        } catch (JsonProcessingException e) {
            throw new GitHubException("GitHub response " + query.operationName() + " is not valid JSON", e);
        }
    }

    /** The status line of an HTTP error, without the response body; a hint for auth failures. */
    static String brief(Throwable e) {
        String m = String.valueOf(e.getMessage());
        int body = m.indexOf(", body=");
        String line = (body >= 0 ? m.substring(0, body) : m).lines().findFirst().orElse("").strip();
        if (line.contains("Code=401")) {
            return line + " (check the GitHub token)";
        }
        return line;
    }

    /** Requests made so far through this instance. */
    public int requests() {
        return requests;
    }

    @Override
    public void close() {
        try {
            client.close();
        } catch (Exception e) {
            // nothing useful to do on shutdown
        }
    }
}
