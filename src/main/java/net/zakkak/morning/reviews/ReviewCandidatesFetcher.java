package net.zakkak.morning.reviews;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;

import jakarta.enterprise.context.ApplicationScoped;
import net.zakkak.morning.config.ReviewCandidatesSection;
import net.zakkak.morning.github.GraphQLQueries;
import net.zakkak.morning.github.Query;
import net.zakkak.morning.prs.Mergeable;
import net.zakkak.morning.prs.ReviewDecision;
import net.zakkak.morning.prs.RollupState;

/** Research R1: a light scan of every open PR, then details for the matching ones only. */
@ApplicationScoped
public class ReviewCandidatesFetcher {

    /** GitHub search returns at most this many results. */
    public static final int SEARCH_LIMIT = 1000;
    /** {@code nodes(ids:)} takes at most 100 IDs. */
    public static final int DETAILS_CHUNK = 100;
    /** CheckRun conclusions and StatusContext states that count as failing. */
    private static final Set<String> FAILING = Set.of("FAILURE", "TIMED_OUT", "STARTUP_FAILURE", "ERROR");

    /** The search string: built from the validated repo only, no other user text (Principle III). */
    static String searchQuery(ReviewCandidatesSection section) {
        return "repo:" + section.repo() + " is:pr is:open -is:draft -author:@me archived:false sort:created-asc";
    }

    public Scan scan(ReviewCandidatesSection section, GraphQLQueries github) {
        String q = searchQuery(section);
        String viewer = null;
        int total = 0;
        List<ScannedPr> prs = new ArrayList<>();
        String after = null;
        do {
            Map<String, Object> vars = new HashMap<>();
            vars.put("q", q);
            vars.put("after", after);
            JsonNode data = github.execute(Query.REVIEW_SCAN, vars);
            if (viewer == null) {
                viewer = text(data.path("viewer"), "login");
            }
            JsonNode search = data.path("search");
            total = search.path("issueCount").asInt();
            for (JsonNode n : search.path("nodes")) {
                if (n.hasNonNull("id") && n.hasNonNull("number")) {
                    prs.add(scanned(n));
                }
            }
            JsonNode page = search.path("pageInfo");
            after = page.path("hasNextPage").asBoolean(false) ? text(page, "endCursor") : null;
        } while (after != null && prs.size() < SEARCH_LIMIT);
        return new Scan(viewer, total, prs);
    }

    /** @param explain also fetch the body, comment texts and failing checks (research R10) */
    public List<PrDetails> details(List<String> ids, boolean explain, GraphQLQueries github) {
        List<PrDetails> out = new ArrayList<>();
        for (int i = 0; i < ids.size(); i += DETAILS_CHUNK) {
            List<String> chunk = ids.subList(i, Math.min(ids.size(), i + DETAILS_CHUNK));
            JsonNode data = github.execute(Query.REVIEW_DETAILS, Map.of("ids", chunk, "explain", explain));
            for (JsonNode n : data.path("nodes")) {
                if (n.hasNonNull("id")) {
                    out.add(details(n));
                }
            }
        }
        return out;
    }

    static ScannedPr scanned(JsonNode n) {
        List<String> labels = new ArrayList<>();
        n.path("labels").path("nodes").forEach(l -> labels.add(text(l, "name")));
        List<String> paths = new ArrayList<>();
        n.path("files").path("nodes").forEach(f -> paths.add(text(f, "path")));
        List<String> requested = new ArrayList<>();
        for (JsonNode r : n.path("reviewRequests").path("nodes")) {
            JsonNode who = r.path("requestedReviewer");
            if ("User".equals(text(who, "__typename")) && text(who, "login") != null) {
                requested.add(text(who, "login"));
            }
        }
        return new ScannedPr(text(n, "id"), n.path("number").asInt(), text(n, "title"), text(n, "url"),
                Instant.parse(text(n, "createdAt")), text(n.path("author"), "login"), n.path("additions").asInt(),
                n.path("deletions").asInt(), n.path("changedFiles").asInt(), labels, paths, requested);
    }

    static PrDetails details(JsonNode n) {
        List<OpinionatedReview> reviews = new ArrayList<>();
        for (JsonNode r : n.path("latestOpinionatedReviews").path("nodes")) {
            ReviewState state = enumOr(ReviewState.class, text(r, "state"), null);
            if (state != null) {
                reviews.add(new OpinionatedReview(text(r.path("author"), "login"), state, text(r.path("commit"), "oid")));
            }
        }
        JsonNode commit = n.path("commits").path("nodes").path(0).path("commit");
        JsonNode rollup = commit.path("statusCheckRollup");
        List<Activity> activity = new ArrayList<>();
        for (JsonNode r : n.path("reviews").path("nodes")) {
            activity.add(new Activity(text(r.path("author"), "login"), Activity.Kind.REVIEW, instant(r, "submittedAt"), null));
        }
        for (JsonNode c : n.path("comments").path("nodes")) {
            activity.add(new Activity(text(c.path("author"), "login"), Activity.Kind.COMMENT, instant(c, "createdAt"),
                    text(c, "bodyText")));
        }
        List<String> failing = new ArrayList<>();
        for (JsonNode c : rollup.path("contexts").path("nodes")) {
            String name = "CheckRun".equals(text(c, "__typename")) ? text(c, "name") : text(c, "context");
            String outcome = "CheckRun".equals(text(c, "__typename")) ? text(c, "conclusion") : text(c, "state");
            if (name != null && FAILING.contains(String.valueOf(outcome))) {
                failing.add(name);
            }
        }
        return new PrDetails(text(n, "id"), enumOr(Mergeable.class, text(n, "mergeable"), Mergeable.UNKNOWN),
                enumOr(ReviewDecision.class, text(n, "reviewDecision"), null), text(n, "headRefOid"),
                enumOr(RollupState.class, text(rollup, "state"), null), reviews, instant(n, "updatedAt"),
                instant(commit, "committedDate"), activity, text(n, "bodyText"), failing);
    }

    private static Instant instant(JsonNode n, String field) {
        String t = text(n, field);
        return t == null ? null : Instant.parse(t);
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n.path(field);
        return v.isNull() || v.isMissingNode() ? null : v.asText();
    }

    private static <E extends Enum<E>> E enumOr(Class<E> type, String value, E fallback) {
        if (value == null) {
            return fallback;
        }
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }
}
