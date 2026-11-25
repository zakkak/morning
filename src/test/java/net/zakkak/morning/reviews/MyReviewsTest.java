package net.zakkak.morning.reviews;

import static net.zakkak.morning.reviews.ReviewFixtures.ME;
import static net.zakkak.morning.reviews.ReviewFixtures.NOW;
import static net.zakkak.morning.reviews.ReviewFixtures.details;
import static net.zakkak.morning.reviews.ReviewFixtures.pr;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

import net.zakkak.morning.prs.Mergeable;
import net.zakkak.morning.prs.ReviewDecision;
import net.zakkak.morning.prs.RollupState;

/** Research R5, refined in R10. */
class MyReviewsTest {

    private static final Reason LABEL = new Reason(Reason.Kind.LABEL, "area/mandrel");
    private static final Instant HEAD = NOW.minusSeconds(86_400L * 5);
    private static final Instant BEFORE = HEAD.minusSeconds(3600);
    private static final Instant AFTER = HEAD.plusSeconds(3600);

    private static MyReviews.Verdict apply(List<Reason> reasons, List<OpinionatedReview> reviews, List<Activity> activity) {
        Match m = new Match(pr(1, "x", List.of(), List.of()), reasons, List.of(), false);
        return MyReviews.apply(m, details(reviews, HEAD, activity), ME);
    }

    private static Activity review(String who, Instant at) {
        return new Activity(who, Activity.Kind.REVIEW, at, null);
    }

    private static Activity comment(String who, Instant at) {
        return new Activity(who, Activity.Kind.COMMENT, at, null);
    }

    @Test
    void myReviewAfterTheHeadCommitBlocks() {
        assertEquals("you approved", apply(List.of(LABEL), List.of(new OpinionatedReview(ME, ReviewState.APPROVED, "head")),
                List.of(review(ME, AFTER))).blocked());
        assertEquals("you requested changes", apply(List.of(LABEL),
                List.of(new OpinionatedReview("Zakkak", ReviewState.CHANGES_REQUESTED, "old")),
                List.of(review(ME, BEFORE), comment(ME, AFTER))).blocked());
    }

    @Test
    void myCommentAfterTheHeadCommitBlocks() {
        MyReviews.Verdict v = apply(List.of(LABEL), List.of(), List.of(comment("someone", AFTER), comment(ME, AFTER)));
        assertTrue(v.hidden());
        assertEquals("you commented", v.blocked());
    }

    @Test
    void aReviewRequestDoesNotUnblock() {
        // as approved 2026-11-25: the rule has no exception for an open review request (live: #45176)
        assertTrue(apply(List.of(Reason.REVIEW_REQUESTED, LABEL), List.of(), List.of(comment(ME, AFTER))).hidden());
    }

    @Test
    void newerCommitsMakeAReReview() {
        MyReviews.Verdict v = apply(List.of(Reason.REVIEW_REQUESTED, LABEL),
                List.of(new OpinionatedReview(ME, ReviewState.CHANGES_REQUESTED, "old")), List.of(review(ME, BEFORE)));
        assertNull(v.blocked());
        assertEquals(List.of(Reason.REVIEW_REQUESTED, Reason.RE_REVIEW, LABEL), v.reasons());
        assertEquals(ReviewState.CHANGES_REQUESTED, v.mine().state());
    }

    @Test
    void onlyOthersActivityIsNeutral() {
        MyReviews.Verdict v = apply(List.of(LABEL), List.of(new OpinionatedReview("a", ReviewState.APPROVED, "head"),
                new OpinionatedReview("b", ReviewState.APPROVED, "old"), new OpinionatedReview("c", ReviewState.CHANGES_REQUESTED, "head")),
                List.of(review("a", AFTER), comment("c", AFTER)));
        assertFalse(v.hidden());
        assertEquals(List.of(LABEL), v.reasons());
        assertEquals(2, v.approvals());
    }

    @Test
    void withoutACommitDateTheReviewCommitDecides() {
        Match m = new Match(pr(1, "x", List.of(), List.of()), List.of(LABEL), List.of(), false);
        PrDetails onHead = details("PR_1", RollupState.SUCCESS, Mergeable.MERGEABLE, ReviewDecision.REVIEW_REQUIRED,
                List.of(new OpinionatedReview(ME, ReviewState.APPROVED, "head")));
        assertEquals("you approved", MyReviews.apply(m, onHead, ME).blocked());
        PrDetails older = details("PR_1", RollupState.SUCCESS, Mergeable.MERGEABLE, ReviewDecision.REVIEW_REQUIRED,
                List.of(new OpinionatedReview(ME, ReviewState.APPROVED, "old")));
        assertEquals(List.of(Reason.RE_REVIEW, LABEL), MyReviews.apply(m, older, ME).reasons());
    }
}
