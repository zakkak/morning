package net.zakkak.morning.github.actions;

import java.io.IOException;
import java.time.Duration;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.kohsuke.github.GitHub;
import org.kohsuke.github.GitHubBuilder;
import org.kohsuke.github.connector.GitHubConnector;

import jakarta.enterprise.context.ApplicationScoped;
import net.zakkak.morning.github.GitHubCredentials;
import net.zakkak.morning.github.GitHubException;

/**
 * Builds the hub4j client for Actions (ADR-0004). With {@code GraphQLClientProducer}, the only
 * reader of {@link GitHubCredentials#token()} (ArchUnit-enforced).
 */
@ApplicationScoped
public class ActionsClientProducer {

    @ConfigProperty(name = "morning.github.api-url")
    String url;

    @ConfigProperty(name = "morning.github.retry-backoff", defaultValue = "1s")
    Duration backoff;

    public ActionsFetcher open(GitHubCredentials credentials) {
        CountingConnector connector = new CountingConnector(GitHubConnector.DEFAULT, backoff);
        try {
            GitHub github = new GitHubBuilder()
                    .withEndpoint(url)
                    .withOAuthToken(credentials.token())
                    .withConnector(connector)
                    .build();
            return new ActionsFetcher(github, connector);
        } catch (IOException e) {
            throw new GitHubException("cannot connect to GitHub: " + e.getMessage(), e);
        }
    }
}
