package net.zakkak.morning.github.gateway;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;

import net.zakkak.morning.config.SecretPatterns;
import net.zakkak.morning.github.GraphQLQueries;
import net.zakkak.morning.github.Query;
import net.zakkak.morning.github.actions.ActionsFetcher;
import net.zakkak.morning.github.actions.JobLog;

/**
 * The LLM tools' only way to GitHub (constitution Principle II, ADR-0003): read-only named queries
 * and already-listed job logs, with every result capped and redacted. It holds no token, only the
 * opened clients. Callers ({@code llm.CiTools}) enforce the per-analysis allowlists; this class
 * re-checks the shapes of the values it is given.
 */
public final class ReadOnlyGitHubGateway {

    public static final int LOG_LINES = 400;
    public static final int LOG_BYTES = 16 * 1024;
    public static final int ISSUE_BODY = 8 * 1024;
    public static final int COMMENT_BYTES = 2 * 1024;
    public static final int SEARCH_RESULTS = 10;
    public static final int FILE_BYTES = 16 * 1024;

    private static final Pattern REPO = Pattern.compile("[A-Za-z0-9-]{1,39}/[A-Za-z0-9._-]{1,100}");
    private static final Pattern REF = Pattern.compile("[A-Za-z0-9._/-]{1,200}");

    private final GraphQLQueries github;
    private final ActionsFetcher actions;

    public ReadOnlyGitHubGateway(GraphQLQueries github, ActionsFetcher actions) {
        this.github = github;
        this.actions = actions;
    }

    /** True if the job was listed in this run, so its log may be read. */
    public boolean knowsJob(long jobId) {
        return actions.knows(jobId);
    }

    /** Lines {@code [from, to]} (1-based) of a listed job's log, ANSI-stripped and capped. */
    public String logLines(long jobId, int from, int to) {
        if (!actions.knows(jobId)) {
            throw new IllegalArgumentException("job " + jobId + " was not fetched in this run");
        }
        JobLog log = actions.log(jobId);
        if (log.text().isEmpty()) {
            return "log unavailable (" + log.status() + ")";
        }
        List<String> lines = log.text().get().lines().toList();
        int start = Math.max(1, from);
        int end = Math.min(Math.min(lines.size(), Math.max(start, to)), start + LOG_LINES - 1);
        StringBuilder sb = new StringBuilder();
        for (int i = start; i <= end; i++) {
            sb.append(i).append(": ").append(clean(lines.get(i - 1))).append('\n');
        }
        sb.append("(log has ").append(lines.size()).append(" lines)\n");
        return cap(sb.toString(), LOG_BYTES);
    }

    public String issue(String repo, int number) {
        String[] r = split(repo);
        JsonNode n = github.execute(Query.TOOL_ISSUE, Map.of("owner", r[0], "name", r[1], "number", number))
                .path("repository").path("issueOrPullRequest");
        if (n.isMissingNode() || n.isNull()) {
            return "not found: " + repo + "#" + number;
        }
        StringBuilder sb = new StringBuilder();
        sb.append(n.path("__typename").asText()).append(' ').append(repo).append('#').append(number).append(": ")
                .append(n.path("title").asText()).append('\n');
        sb.append("state: ").append(n.has("prState") ? n.path("prState").asText() : n.path("state").asText()).append('\n');
        sb.append("labels: ").append(String.join(", ", n.path("labels").path("nodes").valueStream()
                .map(l -> l.path("name").asText()).toList())).append('\n');
        sb.append("body:\n").append(cap(n.path("body").asText(""), ISSUE_BODY)).append('\n');
        for (JsonNode c : n.path("comments").path("nodes")) {
            sb.append("comment by ").append(c.path("author").path("login").asText("?")).append(" at ")
                    .append(c.path("createdAt").asText()).append(":\n").append(cap(c.path("body").asText(""), COMMENT_BYTES))
                    .append('\n');
        }
        return SecretPatterns.redact(sb.toString());
    }

    /** @param query already checked by the caller to name no other repository */
    public String search(String repo, String query) {
        split(repo);
        JsonNode nodes = github.execute(Query.TOOL_SEARCH_ISSUES, Map.of("q", "repo:" + repo + " " + query))
                .path("search").path("nodes");
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (JsonNode n : nodes) {
            if (count++ == SEARCH_RESULTS) {
                break;
            }
            sb.append(n.path("repository").path("nameWithOwner").asText(repo)).append('#').append(n.path("number").asInt())
                    .append(" [").append(n.has("prState") ? "PR " + n.path("prState").asText() : n.path("state").asText())
                    .append("] ").append(n.path("title").asText()).append('\n');
        }
        return SecretPatterns.redact(count == 0 ? "no results\n" : sb.toString());
    }

    public String file(String repo, String ref, String path) {
        String[] r = split(repo);
        if (!REF.matcher(ref).matches() || path.contains("..") || path.startsWith("/")) {
            throw new IllegalArgumentException("invalid ref or path");
        }
        JsonNode o = github.execute(Query.TOOL_FILE, Map.of("owner", r[0], "name", r[1], "expr", ref + ":" + path))
                .path("repository").path("object");
        if (o.isMissingNode() || o.isNull() || !o.has("text")) {
            return "not found: " + repo + "@" + ref + ":" + path;
        }
        return SecretPatterns.redact(cap(o.path("text").asText(""), FILE_BYTES));
    }

    /**
     * One file's diff in a pull request, capped and redacted (001 contracts/llm.md). The caller
     * ({@code llm.PrTools}) has already checked that {@code path} is one of the PR's files.
     */
    public String prFileDiff(String repo, int number, String path) {
        split(repo);
        if (path == null || path.isBlank() || path.contains("..") || path.startsWith("/")) {
            throw new IllegalArgumentException("invalid path");
        }
        return actions.prFilePatch(repo, number, path).map(p -> SecretPatterns.redact(cap(p, FILE_BYTES)))
                .orElse("no diff available for " + path);
    }

    private static String[] split(String repo) {
        if (repo == null || !REPO.matcher(repo).matches()) {
            throw new IllegalArgumentException("invalid repository");
        }
        return repo.split("/", 2);
    }

    private static String clean(String line) {
        return SecretPatterns.redact(line.replaceAll("\u001B\\[[0-9;?]*[ -/]*[@-~]", "")
                .replaceFirst("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?Z ?", ""));
    }

    static String cap(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max) + "\n… (truncated)";
    }
}
