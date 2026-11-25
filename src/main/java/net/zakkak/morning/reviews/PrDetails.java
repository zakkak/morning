package net.zakkak.morning.reviews;

import java.util.List;

import net.zakkak.morning.prs.Mergeable;
import net.zakkak.morning.prs.ReviewDecision;
import net.zakkak.morning.prs.RollupState;

/**
 * One PR from {@code review-details.graphql}.
 *
 * @param rollup null when the head commit has no checks
 * @param reviewDecision null when no review policy applies
 * @param bodyText null unless requested (only for {@code --explain})
 */
public record PrDetails(String id, Mergeable mergeable, ReviewDecision reviewDecision, String headOid, RollupState rollup,
        List<OpinionatedReview> latestReviews, String bodyText) {

    public PrDetails {
        latestReviews = List.copyOf(latestReviews);
    }
}
