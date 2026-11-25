package net.zakkak.morning.reviews;

import java.util.List;

/**
 * One listed PR.
 *
 * @param approvals approvals by others, from their latest opinionated reviews
 * @param why the facts of the Why column (research R10), written by code
 * @param terms the non-zero score terms, in {@code WEIGHT_KEYS} order
 * @param hint null without {@code --explain}, and for rows below {@code explain-top}
 */
public record Candidate(ScannedPr pr, PrDetails details, List<Reason> reasons, List<String> matchingPaths, boolean tooBig,
        CiState ci, int approvals, List<String> why, double score, List<ScoreTerm> terms, Hint hint) {

    public Candidate {
        reasons = List.copyOf(reasons);
        matchingPaths = List.copyOf(matchingPaths);
        why = List.copyOf(why);
        terms = List.copyOf(terms);
    }

    public Candidate withHint(Hint h) {
        return new Candidate(pr, details, reasons, matchingPaths, tooBig, ci, approvals, why, score, terms, h);
    }

    public Candidate withDetails(PrDetails d) {
        return new Candidate(pr, d, reasons, matchingPaths, tooBig, ci, approvals, why, score, terms, hint);
    }
}
