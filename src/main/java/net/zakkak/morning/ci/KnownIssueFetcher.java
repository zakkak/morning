package net.zakkak.morning.ci;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.fasterxml.jackson.databind.JsonNode;

import net.zakkak.morning.github.GraphQLQueries;
import net.zakkak.morning.github.Query;

/**
 * Tracking-issue comments and known-issue status in two aliased GraphQL requests per section
 * (SC-002, research R6). Documents have fixed slots; every slot's variables are always sent,
 * because GitHub rejects omitted non-null variables even with defaults.
 */
public final class KnownIssueFetcher {

    static final int TRACKING_SLOTS = 20;
    static final int STATUS_SLOTS = 50;

    /** A tracking issue's comments (oldest first) and its latest reopen. */
    public record Tracking(IssueRef ref, Instant reopenedAt, List<ReferenceExtractor.Comment> comments, int totalComments) {
    }

    private final GraphQLQueries github;
    private final List<String> warnings = new ArrayList<>();

    public KnownIssueFetcher(GraphQLQueries github) {
        this.github = github;
    }

    public List<String> warnings() {
        return warnings;
    }

    public Map<IssueRef, Tracking> tracking(List<IssueRef> refs) {
        Map<IssueRef, Tracking> out = new LinkedHashMap<>();
        for (List<IssueRef> batch : batches(refs, TRACKING_SLOTS, "tracking issues")) {
            JsonNode data = github.execute(Query.TRACKING_ISSUES, variables(batch, TRACKING_SLOTS));
            for (int i = 0; i < batch.size(); i++) {
                JsonNode issue = data.path("t" + i).path("issue");
                if (issue.isMissingNode() || issue.isNull()) {
                    warnings.add("tracking issue " + batch.get(i) + " not found");
                    continue;
                }
                List<ReferenceExtractor.Comment> comments = new ArrayList<>();
                for (JsonNode c : issue.path("comments").path("nodes")) {
                    comments.add(new ReferenceExtractor.Comment(Instant.parse(c.path("createdAt").asText()), c.path("body").asText("")));
                }
                Instant reopened = null;
                for (JsonNode e : issue.path("timelineItems").path("nodes")) {
                    if (e.hasNonNull("createdAt")) {
                        reopened = Instant.parse(e.path("createdAt").asText());
                    }
                }
                out.put(batch.get(i), new Tracking(batch.get(i), reopened, comments, issue.path("comments").path("totalCount").asInt(comments.size())));
            }
        }
        return out;
    }

    public Map<IssueRef, KnownIssue> status(List<IssueRef> refs) {
        Map<IssueRef, KnownIssue> out = new HashMap<>();
        for (List<IssueRef> batch : batches(refs, STATUS_SLOTS, "known issues")) {
            JsonNode data = github.execute(Query.ISSUE_STATUS, variables(batch, STATUS_SLOTS));
            for (int i = 0; i < batch.size(); i++) {
                JsonNode node = data.path("k" + i).path("issueOrPullRequest");
                if (node.isMissingNode() || node.isNull()) {
                    continue;
                }
                IssueRef ref = batch.get(i);
                parse(ref, node).ifPresent(k -> out.put(ref, k));
            }
        }
        return out;
    }

    static Optional<KnownIssue> parse(IssueRef ref, JsonNode n) {
        String type = n.path("__typename").asText();
        if ("PullRequest".equals(type)) {
            String state = n.path("merged").asBoolean() ? "MERGED" : n.path("prState").asText("OPEN");
            return Optional.of(new KnownIssue(ref, n.path("url").asText(ref.url()), n.path("title").asText(), "PR", state, null,
                    List.of(), List.of(), KnownIssueClassifier.classify("PR", state, null, List.of(), List.of())));
        }
        if (!"Issue".equals(type)) {
            return Optional.empty();
        }
        List<String> assignees = n.path("assignees").path("nodes").valueStream().map(a -> a.path("login").asText()).toList();
        List<LinkedPr> prs = new ArrayList<>();
        for (JsonNode p : n.path("closedByPullRequestsReferences").path("nodes")) {
            prs.add(pr(p, true));
        }
        for (JsonNode e : n.path("timelineItems").path("nodes")) {
            JsonNode source = e.path("source");
            if (source.has("number")) {
                LinkedPr p = pr(source, e.path("willCloseTarget").asBoolean());
                if (prs.stream().noneMatch(x -> x.ref().equals(p.ref()))) {
                    prs.add(p);
                }
            }
        }
        String state = n.path("state").asText();
        String reason = n.path("stateReason").isNull() ? null : n.path("stateReason").asText(null);
        return Optional.of(new KnownIssue(ref, n.path("url").asText(ref.url()), n.path("title").asText(), "ISSUE", state, reason,
                assignees, prs, KnownIssueClassifier.classify("ISSUE", state, reason, assignees, prs)));
    }

    private static LinkedPr pr(JsonNode p, boolean closes) {
        String repo = p.path("repository").path("nameWithOwner").asText();
        String state = p.path("merged").asBoolean() ? "MERGED" : p.path("state").asText();
        return new LinkedPr(new IssueRef(repo, p.path("number").asInt()), state, closes);
    }

    private List<List<IssueRef>> batches(List<IssueRef> refs, int slots, String what) {
        List<List<IssueRef>> out = new ArrayList<>();
        for (int i = 0; i < refs.size(); i += slots) {
            out.add(refs.subList(i, Math.min(refs.size(), i + slots)));
        }
        if (out.size() > 1) {
            warnings.add(refs.size() + " " + what + ": " + out.size() + " requests instead of 1");
        }
        return out;
    }

    static Map<String, Object> variables(List<IssueRef> batch, int slots) {
        Map<String, Object> v = new HashMap<>();
        for (int i = 0; i < slots; i++) {
            boolean used = i < batch.size();
            v.put("o" + i, used ? batch.get(i).owner() : "");
            v.put("r" + i, used ? batch.get(i).name() : "");
            v.put("n" + i, used ? batch.get(i).number() : 0);
            v.put("s" + i, !used);
        }
        return v;
    }
}
