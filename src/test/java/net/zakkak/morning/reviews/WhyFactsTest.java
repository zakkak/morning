package net.zakkak.morning.reviews;

import static net.zakkak.morning.reviews.ReviewFixtures.ME;
import static net.zakkak.morning.reviews.ReviewFixtures.NOW;
import static net.zakkak.morning.reviews.ReviewFixtures.pr;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

import net.zakkak.morning.prs.Mergeable;
import net.zakkak.morning.prs.ReviewDecision;
import net.zakkak.morning.prs.RollupState;

/** Research R10: the Why column is written by code. */
class WhyFactsTest {

    private static List<String> facts(List<String> labels, List<Reason> reasons, RollupState rollup, Mergeable mergeable,
            List<OpinionatedReview> reviews, Instant updatedAt, Instant headAt) {
        Match m = new Match(pr(1, "x", labels, List.of()), reasons, List.of(), false);
        PrDetails d = new PrDetails("PR_1", mergeable, ReviewDecision.REVIEW_REQUIRED, "head", rollup, reviews, updatedAt,
                headAt, List.of(), null, List.of());
        return WhyFacts.of(m, d, MyReviews.apply(m, d, ME), ME, List.of("triage/on-ice"), NOW);
    }

    @Test
    void reviewRequestedGreenAndAlone() {
        List<String> f = facts(List.of(), List.of(Reason.REVIEW_REQUESTED), RollupState.SUCCESS, Mergeable.MERGEABLE,
                List.of(), NOW, NOW);
        assertEquals("Review requested from you, CI green, no other reviews", WhyFacts.sentence(f));
    }

    @Test
    void reReviewSaysWhenTheAuthorPushed() {
        Instant pushed = Instant.parse("2026-11-17T02:42:03Z");
        List<String> f = facts(List.of(), List.of(new Reason(Reason.Kind.PATH, "g")), RollupState.FAILURE, Mergeable.UNKNOWN,
                List.of(new OpinionatedReview(ME, ReviewState.CHANGES_REQUESTED, "old"),
                        new OpinionatedReview("galderz", ReviewState.APPROVED, "head")), NOW, pushed);
        assertEquals("You requested changes; the author pushed on 11-17, CI failing, approved by galderz", WhyFacts.sentence(f));
        List<String> approved = facts(List.of(), List.of(), RollupState.PENDING, Mergeable.UNKNOWN,
                List.of(new OpinionatedReview(ME, ReviewState.APPROVED, "old")), NOW, pushed);
        assertEquals("you approved; new commits on 11-17", approved.get(0));
        assertEquals("CI running", approved.get(1));
    }

    @Test
    void conflictsOnHoldAndStalled() {
        List<String> f = facts(List.of("Triage/On-Ice"), List.of(), null, Mergeable.CONFLICTING,
                List.of(new OpinionatedReview("franz1981", ReviewState.CHANGES_REQUESTED, "head")),
                Instant.parse("2025-06-01T00:00:00Z"), null);
        assertEquals(List.of("no CI", "changes requested by franz1981", "merge conflicts", "on hold (Triage/On-Ice)",
                "stalled since 2025-06-01"), f);
        List<String> recent = facts(List.of(), List.of(), null, Mergeable.MERGEABLE, List.of(), NOW.minusSeconds(86_400L * 29), null);
        assertEquals(List.of("no CI", "no other reviews"), recent);
        List<String> sameYear = facts(List.of(), List.of(), null, Mergeable.MERGEABLE, List.of(),
                Instant.parse("2026-01-12T00:00:00Z"), null);
        assertEquals("stalled since 01-12", sameYear.get(2));
    }
}
