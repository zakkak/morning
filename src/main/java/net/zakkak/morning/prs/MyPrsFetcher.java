package net.zakkak.morning.prs;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;

import jakarta.enterprise.context.ApplicationScoped;
import net.zakkak.morning.config.MyPrsSection;
import net.zakkak.morning.github.GitHubException;
import net.zakkak.morning.github.GraphQLQueries;
import net.zakkak.morning.github.Query;

/**
 * Fetches and analyses one {@code my-prs} section with 1 request, plus 1 per extra page of checks
 * and, when some check fails, 1 plus 1 per distinct base branch of a failing PR (SC-001):
 * <ol>
 * <li>{@code MyPrs}: search with rollups;</li>
 * <li>{@code PrChecksPage}: only for PRs with more than 100 checks;</li>
 * <li>{@code AttemptsAndPeers}: only when some check fails. It also fetches other people's open
 * PRs, but only for repositories where a failing PR of mine has no other PR of mine on the same
 * base to compare with (rule C, research R11);</li>
 * <li>{@code BaseHistory}: one per base branch of a failing PR (research R4). Together they took
 * GitHub past its time limit, so each branch is its own request, and a failed one only leaves
 * the "fails on base" rule out for that branch, with a note.</li>
 * </ol>
 */
@ApplicationScoped
public class MyPrsFetcher {

    static final int PAGE_SIZE = 50;

    Clock clock = Clock.systemUTC();

    public MyPrsReport fetch(MyPrsSection section, GraphQLQueries github) {
        int before = github.requests();
        List<String> warnings = new ArrayList<>();

        JsonNode search = github.execute(Query.MY_PRS, Map.of("q", searchQuery(section))).path("search");
        List<PullRequestNode> prs = new ArrayList<>();
        for (JsonNode node : search.path("nodes")) {
            if (node.hasNonNull("id")) {
                prs.add(PrJson.pullRequest(node));
            }
        }
        int total = search.path("issueCount").asInt(prs.size());
        if (total > prs.size()) {
            warnings.add("showing " + prs.size() + " of " + total + " open PRs");
        }

        for (int i = 0; i < prs.size(); i++) {
            prs.set(i, allChecks(prs.get(i), github));
        }

        Map<String, BaseHistory> bases = new HashMap<>();
        Map<String, CheckAttempts> attempts = new HashMap<>();
        Map<String, List<PeerPr>> others = new HashMap<>();
        List<PullRequestNode> failing = prs.stream().filter(PullRequestNode::hasFailingCheck).toList();
        if (!failing.isEmpty()) {
            List<String> refIds = new ArrayList<>(new LinkedHashSet<>(
                    failing.stream().map(PullRequestNode::baseRefId).filter(id -> id != null).toList()));
            List<String> prIds = failing.stream().map(PullRequestNode::id).toList();
            List<String> repoIds = new ArrayList<>(new LinkedHashSet<>(failing.stream()
                    .filter(pr -> myPeers(pr, prs).isEmpty()).map(PullRequestNode::repoId)
                    .filter(id -> id != null).toList()));
            JsonNode data = github.execute(Query.ATTEMPTS_AND_PEERS, Map.of("prIds", prIds, "repoIds", repoIds));
            for (String refId : refIds) {
                try {
                    JsonNode ref = github.execute(Query.BASE_HISTORY, Map.of("refId", refId)).path("base");
                    if (ref.hasNonNull("id")) {
                        BaseHistory h = PrJson.baseHistory(ref);
                        bases.put(h.refId(), h);
                    }
                } catch (GitHubException e) {
                    PullRequestNode pr = failing.stream().filter(p -> refId.equals(p.baseRefId())).findFirst().orElseThrow();
                    warnings.add("base branch " + pr.repo() + " " + pr.baseRefName()
                            + " not checked for \"fails on base\": " + e.getMessage());
                }
            }
            for (JsonNode pr : data.path("attempts")) {
                if (pr.hasNonNull("id")) {
                    CheckAttempts a = PrJson.attempts(pr);
                    attempts.put(a.prId(), a);
                }
            }
            for (JsonNode repo : data.path("others")) {
                if (repo.hasNonNull("id")) {
                    others.put(PrJson.text(repo, "id"), PrJson.peers(repo));
                }
            }
        }

        List<PullRequestStatus> statuses = new ArrayList<>();
        for (PullRequestNode pr : prs) {
            List<PeerPr> mine = myPeers(pr, prs);
            Peers peers = !mine.isEmpty() ? new Peers(mine, true)
                    : new Peers(others.getOrDefault(pr.repoId(), List.of()), false);
            List<CheckFailure> failures = FailureClassifier.classify(pr,
                    bases.getOrDefault(pr.baseRefId(), BaseHistory.EMPTY),
                    attempts.getOrDefault(pr.id(), CheckAttempts.EMPTY), peers);
            statuses.add(PrSorter.analyse(pr, failures));
        }
        return new MyPrsReport(section.name(), clock.instant(), PrSorter.sort(statuses),
                github.requests() - before, warnings);
    }

    /**
     * Changed files of {@code prIds} and texts of the check runs {@code checkIds}, in one request
     * (research R15); no request when both are empty.
     */
    public RelatednessContext relatednessContext(List<String> prIds, List<String> checkIds, GraphQLQueries github) {
        if (prIds.isEmpty() && checkIds.isEmpty()) {
            return RelatednessContext.EMPTY;
        }
        JsonNode data = github.execute(Query.PR_RELATEDNESS, Map.of("prIds", prIds, "checkIds", checkIds));
        Map<String, List<net.zakkak.morning.llm.ChangedFile>> files = new HashMap<>();
        Map<String, Integer> counts = new HashMap<>();
        for (JsonNode pr : data.path("prs")) {
            if (!pr.hasNonNull("id")) {
                continue;
            }
            List<net.zakkak.morning.llm.ChangedFile> list = new ArrayList<>();
            for (JsonNode f : pr.path("files").path("nodes")) {
                list.add(new net.zakkak.morning.llm.ChangedFile(PrJson.text(f, "path"), f.path("additions").asInt(),
                        f.path("deletions").asInt()));
            }
            files.put(PrJson.text(pr, "id"), list);
            counts.put(PrJson.text(pr, "id"), pr.path("changedFiles").asInt(list.size()));
        }
        Map<String, String> texts = new HashMap<>();
        for (JsonNode c : data.path("checks")) {
            if (!c.hasNonNull("id")) {
                continue;
            }
            String text = java.util.stream.Stream.of("title", "summary", "text").map(k -> PrJson.text(c, k))
                    .filter(t -> t != null && !t.isBlank()).collect(java.util.stream.Collectors.joining("\n\n"));
            texts.put(PrJson.text(c, "id"), text);
        }
        return new RelatednessContext(files, counts, texts);
    }

    /** My other open PRs in the same repository and on the same base branch (rule A). */
    static List<PeerPr> myPeers(PullRequestNode pr, List<PullRequestNode> all) {
        return all.stream()
                .filter(o -> !o.id().equals(pr.id()))
                .filter(o -> o.repo() != null && o.repo().equals(pr.repo()))
                .filter(o -> o.baseRefName() != null && o.baseRefName().equals(pr.baseRefName()))
                .map(PeerPr::of)
                .toList();
    }

    private static PullRequestNode allChecks(PullRequestNode pr, GraphQLQueries github) {
        PullRequestNode current = pr;
        while (current.checksHasNextPage() && current.checksEndCursor() != null) {
            JsonNode contexts = github.execute(Query.PR_CHECKS_PAGE,
                    Map.of("id", current.id(), "after", current.checksEndCursor()))
                    .path("node").path("commits").path("nodes").path(0).path("commit")
                    .path("statusCheckRollup").path("contexts");
            current = current.withMoreChecks(PrJson.checks(contexts),
                    contexts.path("pageInfo").path("hasNextPage").asBoolean(false),
                    PrJson.text(contexts.path("pageInfo"), "endCursor"));
        }
        return current;
    }

    /** GitHub search qualifiers only; org names are validated by the config loader. */
    static String searchQuery(MyPrsSection section) {
        StringBuilder q = new StringBuilder("is:pr is:open author:@me archived:false");
        section.includeOrgs().forEach(o -> q.append(" org:").append(o));
        section.excludeOrgs().forEach(o -> q.append(" -org:").append(o));
        q.append(" sort:updated-asc");
        return q.toString();
    }
}
