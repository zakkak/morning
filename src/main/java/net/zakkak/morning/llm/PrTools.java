package net.zakkak.morning.llm;

import java.util.Locale;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import net.zakkak.morning.github.gateway.ReadOnlyGitHubGateway;

/**
 * The relatedness call's one read-only tool (001 contracts/llm.md). Every check happens here,
 * before any gateway call: a refused call fetches nothing. The result is capped and redacted by
 * the gateway.
 */
public final class PrTools {

    static final String EXHAUSTED = "budget exhausted";

    private final ReadOnlyGitHubGateway gateway;
    private final PrToolScope scope;

    public PrTools(ReadOnlyGitHubGateway gateway, PrToolScope scope) {
        this.gateway = gateway;
        this.scope = scope;
    }

    @Tool("Read the diff of one changed file of the pull request under analysis; at most 16 KB. Only one call is allowed.")
    public String getPrDiff(@P("the file path, one of the input's changedFiles") String path) {
        if (!scope.pathAllowed(path)) {
            return "refused: " + path + " is not one of the pull request's changed files";
        }
        if (!scope.take()) {
            return EXHAUSTED;
        }
        try {
            return gateway.prFileDiff(scope.repo(), scope.number(), path);
        } catch (IllegalArgumentException e) {
            return "refused: " + e.getMessage();
        } catch (RuntimeException e) {
            return "error: " + e.getClass().getSimpleName().toLowerCase(Locale.ROOT);
        }
    }
}
