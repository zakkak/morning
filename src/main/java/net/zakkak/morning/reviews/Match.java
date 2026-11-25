package net.zakkak.morning.reviews;

import java.util.List;

/**
 * A relevant PR before details: the output of {@link InterestMatcher}.
 *
 * @param matchingPaths every changed file that matches a glob (empty when {@code tooBig})
 * @param tooBig more than 100 changed files: paths were not matched (clarified 2026-11-24)
 */
public record Match(ScannedPr pr, List<Reason> reasons, List<String> matchingPaths, boolean tooBig) {

    public Match {
        reasons = List.copyOf(reasons);
        matchingPaths = List.copyOf(matchingPaths);
    }
}
