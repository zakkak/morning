package net.zakkak.morning.reviews;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import net.zakkak.morning.llm.LlmUsage;

/**
 * The result of one {@code review-candidates} section (contracts/output-json.md).
 *
 * @param viewer my login
 * @param scanned PRs scanned (at most 1,000; a warning says when there were more)
 * @param blocked relevant PRs waiting on their authors (research R10)
 * @param llm null without {@code --explain}
 */
public record ReviewCandidatesReport(String section, String repo, String viewer, Instant generatedAt, int scanned,
        List<Candidate> candidates, List<Blocked> blocked, LlmUsage llm, int graphqlRequests, List<String> warnings) {

    public ReviewCandidatesReport {
        candidates = List.copyOf(candidates);
        blocked = List.copyOf(blocked);
        warnings = List.copyOf(warnings);
    }

    public ReviewCandidatesReport withWarnings(List<String> more) {
        List<String> all = new ArrayList<>(warnings);
        all.addAll(more);
        return new ReviewCandidatesReport(section, repo, viewer, generatedAt, scanned, candidates, blocked, llm,
                graphqlRequests, all);
    }

    public ReviewCandidatesReport with(List<Candidate> newCandidates, LlmUsage usage) {
        return new ReviewCandidatesReport(section, repo, viewer, generatedAt, scanned, newCandidates, blocked, usage,
                graphqlRequests, warnings);
    }
}
