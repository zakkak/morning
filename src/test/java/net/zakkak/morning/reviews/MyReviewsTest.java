package net.zakkak.morning.reviews;

import static net.zakkak.morning.reviews.ReviewFixtures.ME;
import static net.zakkak.morning.reviews.ReviewFixtures.details;
import static net.zakkak.morning.reviews.ReviewFixtures.pr;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import net.zakkak.morning.prs.Mergeable;
import net.zakkak.morning.prs.ReviewDecision;
import net.zakkak.morning.prs.RollupState;

/** Research R5. */
class MyReviewsTest {

    private static final Reason LABEL = new Reason(Reason.Kind.LABEL, "area/mandrel");

    private static MyReviews.Verdict apply(List<Reason> reasons, OpinionatedReview... reviews) {
        Match m = new Match(pr(1, "x", List.of(), List.of()), reasons, List.of(), false);
        return MyReviews.apply(m, details("PR_1", RollupState.SUCCESS, Mergeable.MERGEABLE,
                ReviewDecision.REVIEW_REQUIRED, List.of(reviews)), ME);
    }

    @Test
    void myApprovalOnHeadHides() {
        assertTrue(apply(List.of(LABEL), new OpinionatedReview(ME, ReviewState.APPROVED, "head")).hidden());
    }

    @Test
    void myChangeRequestOnHeadHides() {
        assertTrue(apply(List.of(LABEL), new OpinionatedReview("Zakkak", ReviewState.CHANGES_REQUESTED, "head")).hidden());
    }

    @Test
    void myReviewOnAnOlderCommitIsAReReview() {
        MyReviews.Verdict v = apply(List.of(Reason.REVIEW_REQUESTED, LABEL),
                new OpinionatedReview(ME, ReviewState.CHANGES_REQUESTED, "older"));
        assertFalse(v.hidden());
        assertEquals(List.of(Reason.REVIEW_REQUESTED, Reason.RE_REVIEW, LABEL), v.reasons());
        assertEquals(List.of(Reason.RE_REVIEW, LABEL),
                apply(List.of(LABEL), new OpinionatedReview(ME, ReviewState.APPROVED, "older")).reasons());
    }

    @Test
    void othersReviewsOnlyCountApprovals() {
        MyReviews.Verdict v = apply(List.of(LABEL), new OpinionatedReview("a", ReviewState.APPROVED, "head"),
                new OpinionatedReview("b", ReviewState.APPROVED, "older"),
                new OpinionatedReview("c", ReviewState.CHANGES_REQUESTED, "head"));
        assertFalse(v.hidden());
        assertEquals(List.of(LABEL), v.reasons());
        assertEquals(2, v.approvals());
    }

    @Test
    void myApprovalIsNotCounted() {
        assertEquals(0, apply(List.of(LABEL), new OpinionatedReview(ME, ReviewState.APPROVED, "older")).approvals());
    }
}
