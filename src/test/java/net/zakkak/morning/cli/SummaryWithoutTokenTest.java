package net.zakkak.morning.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import net.zakkak.morning.cache.ResultStore;
import net.zakkak.morning.config.ConfigLoader;
import net.zakkak.morning.github.CredentialsException;
import net.zakkak.morning.github.GitHubCredentials;
import net.zakkak.morning.github.TokenResolver;

/**
 * FR-002 (analysis U1): `morning summary` needs no GitHub token. Surefire always sets GITHUB_TOKEN,
 * so the runner is built by hand with a resolver that always fails.
 */
@QuarkusTest
class SummaryWithoutTokenTest {

    @Inject
    ConfigLoader configLoader;

    @TempDir
    Path cache;

    @Test
    void summaryRunsWithoutAToken() throws Exception {
        new ResultStore(cache).save("My PRs", "my-prs",
                new ObjectMapper().readTree(Path.of("src/test/resources/fixtures/summary/my-prs.json").toFile()),
                Instant.parse("2026-11-25T08:02:00Z"));
        SectionRunner runner = new SectionRunner();
        runner.configLoader = configLoader;
        runner.tokenResolver = new TokenResolver() {
            @Override
            public GitHubCredentials resolve() {
                throw new CredentialsException("GitHub token not found");
            }
        };
        runner.clock = Clock.fixed(Instant.parse("2026-11-25T08:05:00Z"), ZoneOffset.UTC);
        runner.llmKeyCheck = new LlmKeyCheck();
        runner.llmKeyCheck.keyEnv = LlmKeyCheck.KEY_ENV;
        runner.cacheDir = Optional.of(cache.toString());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        runner.out = new PrintStream(out, true, StandardCharsets.UTF_8);
        runner.err = new PrintStream(err, true, StandardCharsets.UTF_8);

        int exit = runner.run(new GlobalOptions(Path.of("src/test/resources/config/summary-e2e.yaml"), List.of(),
                OutputFormat.md, null, true), "summary");

        assertEquals(0, exit, err.toString(StandardCharsets.UTF_8));
        assertTrue(out.toString(StandardCharsets.UTF_8).contains("| 1 | changes requested |"), out.toString(StandardCharsets.UTF_8));
    }
}
