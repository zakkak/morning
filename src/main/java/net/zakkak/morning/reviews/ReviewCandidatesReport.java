package net.zakkak.morning.reviews;

import java.time.Instant;
import java.util.List;

import net.zakkak.morning.llm.LlmUsage;

/**
 * The result of one {@code review-candidates} section (contracts/output-json.md).
 *
 * @param scanned PRs scanned (at most 1,000; a warning says when there were more)
 * @param hiddenReviewed relevant PRs hidden because I reviewed their head commit (research R5)
 * @param llm null without {@code --explain}
 */
public record ReviewCandidatesReport(String section, String repo, Instant generatedAt, int scanned,
        List<Candidate> candidates, int hiddenReviewed, LlmUsage llm, int graphqlRequests, List<String> warnings) {

    public ReviewCandidatesReport {
        candidates = List.copyOf(candidates);
        warnings = List.copyOf(warnings);
    }

    public ReviewCandidatesReport with(List<Candidate> newCandidates, LlmUsage usage) {
        return new ReviewCandidatesReport(section, repo, generatedAt, scanned, newCandidates, hiddenReviewed, usage,
                graphqlRequests, warnings);
    }
}
