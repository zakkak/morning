package net.zakkak.morning.llm;

import java.util.Locale;
import java.util.regex.Pattern;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import net.zakkak.morning.github.gateway.ReadOnlyGitHubGateway;

/**
 * The root-cause call's read-only tools (contracts/llm.md). Every check happens here, before any
 * gateway call: a refused call fetches nothing. Results are capped and redacted by the gateway.
 */
public final class CiTools {

    static final String EXHAUSTED = "budget exhausted";
    private static final Pattern SCOPE_QUALIFIER = Pattern.compile("(?i)(^|\\s|-)(repo|org|user):");

    private final ReadOnlyGitHubGateway gateway;
    private final ToolScope scope;

    public CiTools(ReadOnlyGitHubGateway gateway, ToolScope scope) {
        this.gateway = gateway;
        this.scope = scope;
    }

    @Tool("Read more lines of a failed job's log. Lines are 1-based; at most 400 lines per call.")
    public String moreLog(@P("the job ID, one of the input's jobIds") long jobId, @P("first line") int fromLine,
            @P("last line") int toLine) {
        if (!scope.jobAllowed(jobId)) {
            return refused("job " + jobId + " was not fetched in this run");
        }
        if (!scope.take()) {
            return EXHAUSTED;
        }
        return call(() -> gateway.logLines(jobId, fromLine, toLine));
    }

    @Tool("Read an issue or PR: title, state, labels, body and the last 5 comments.")
    public String getIssue(@P("owner/name of the repository") String repo, @P("issue or PR number") int number) {
        if (!scope.repoAllowed(repo)) {
            return refused("repository " + repo + " is not allowed");
        }
        if (!scope.take()) {
            return EXHAUSTED;
        }
        return call(() -> gateway.issue(repo, number));
    }

    @Tool("Search issues and PRs of one repository with GitHub search syntax; at most 10 results.")
    public String searchIssues(@P("owner/name of the repository") String repo, @P("search terms, without repo:, org: or user:") String query) {
        if (!scope.repoAllowed(repo)) {
            return refused("repository " + repo + " is not allowed");
        }
        if (query == null || SCOPE_QUALIFIER.matcher(query).find()) {
            return refused("the query may not contain repo:, org: or user:");
        }
        if (!scope.take()) {
            return EXHAUSTED;
        }
        return call(() -> gateway.search(repo, query.strip()));
    }

    @Tool("Read a file of a repository at a branch, tag or commit; at most 16 KB.")
    public String getFile(@P("owner/name of the repository") String repo, @P("branch, tag or commit SHA") String ref,
            @P("path in the repository") String path) {
        if (!scope.repoAllowed(repo)) {
            return refused("repository " + repo + " is not allowed");
        }
        if (path == null || ref == null || path.contains("..")) {
            return refused("invalid path");
        }
        if (!scope.take()) {
            return EXHAUSTED;
        }
        return call(() -> gateway.file(repo, ref, path));
    }

    private static String refused(String why) {
        return "refused: " + why;
    }

    private static String call(java.util.function.Supplier<String> s) {
        try {
            return s.get();
        } catch (IllegalArgumentException e) {
            return refused(e.getMessage());
        } catch (RuntimeException e) {
            return "error: " + e.getClass().getSimpleName().toLowerCase(Locale.ROOT);
        }
    }
}
