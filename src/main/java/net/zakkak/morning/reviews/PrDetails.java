package net.zakkak.morning.reviews;

import java.time.Instant;
import java.util.List;

import net.zakkak.morning.prs.Mergeable;
import net.zakkak.morning.prs.ReviewDecision;
import net.zakkak.morning.prs.RollupState;

/**
 * One PR from {@code review-details.graphql}.
 *
 * @param rollup null when the head commit has no checks
 * @param reviewDecision null when no review policy applies
 * @param headCommittedAt the head commit's committer date: the last push, as far as GraphQL tells
 * @param activity the last 20 reviews and 30 comments, by anyone
 * @param bodyText null unless fetched for {@code --explain}
 * @param failingChecks the head commit's failing checks; empty unless fetched for {@code --explain}
 */
public record PrDetails(String id, Mergeable mergeable, ReviewDecision reviewDecision, String headOid, RollupState rollup,
        List<OpinionatedReview> latestReviews, Instant updatedAt, Instant headCommittedAt, List<Activity> activity,
        String bodyText, List<String> failingChecks) {

    public PrDetails {
        latestReviews = List.copyOf(latestReviews);
        activity = List.copyOf(activity);
        failingChecks = List.copyOf(failingChecks);
    }
}
