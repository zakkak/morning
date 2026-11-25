package net.zakkak.morning.reviews;

import static net.zakkak.morning.reviews.ReviewFixtures.ME;
import static net.zakkak.morning.reviews.ReviewFixtures.NOW;
import static net.zakkak.morning.reviews.ReviewFixtures.details;
import static net.zakkak.morning.reviews.ReviewFixtures.pr;
import static net.zakkak.morning.reviews.ReviewFixtures.with;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import net.zakkak.morning.prs.Mergeable;
import net.zakkak.morning.prs.ReviewDecision;
import net.zakkak.morning.prs.RollupState;

/** Research R6; spec 003 US1 scenarios 4, 7 and 8. */
class ScorerTest {

    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final Reason LABEL = new Reason(Reason.Kind.LABEL, "area/mandrel");

    private final Scorer scorer = new Scorer(Weights.of(Map.of()), List.of("triage/on-ice"), CLOCK);

    /** A PR that scores nothing by default: created now, too big for "small", no checks, unknown mergeability. */
    private static ScannedPr base(int number) {
        return with(pr(number, "x", List.of("area/mandrel"), List.of()), 5, List.of(), NOW, 500);
    }

    private static Candidate score(Scorer s, ScannedPr p, List<Reason> reasons, PrDetails d, boolean tooBig) {
        Match m = new Match(p, reasons, List.of(), tooBig);
        return s.candidate(m, d, MyReviews.apply(m, d, ME), List.of());
    }

    private Candidate score(ScannedPr p, PrDetails d) {
        return score(scorer, p, List.of(LABEL), d, false);
    }

    private static PrDetails plain(ScannedPr p) {
        return details(p.id(), null, Mergeable.UNKNOWN, ReviewDecision.REVIEW_REQUIRED, List.of());
    }

    @Test
    void nothingScoresZero() {
        Candidate c = score(base(1), plain(base(1)));
        assertEquals(0.0, c.score());
        assertEquals(List.of(), c.terms());
        assertEquals(CiState.NONE, c.ci());
    }

    @Test
    void eachWeightAlone() {
        ScannedPr p = base(1);
        assertEquals(List.of(new ScoreTerm("review-requested", 4.0)),
                score(scorer, p, List.of(Reason.REVIEW_REQUESTED), plain(p), false).terms());
        assertEquals(List.of(new ScoreTerm("re-review", 4.0)), score(p, details(p.id(), null, Mergeable.UNKNOWN,
                ReviewDecision.REVIEW_REQUIRED, List.of(new OpinionatedReview(ME, ReviewState.APPROVED, "older")))).terms());
        assertEquals(List.of(new ScoreTerm("ci-green", 2.0)), score(p, details(p.id(), RollupState.SUCCESS,
                Mergeable.UNKNOWN, ReviewDecision.REVIEW_REQUIRED, List.of())).terms());
        assertEquals(List.of(new ScoreTerm("approved-awaiting-more", 1.0)), score(p, details(p.id(), null,
                Mergeable.UNKNOWN, ReviewDecision.REVIEW_REQUIRED, List.of(new OpinionatedReview("a", ReviewState.APPROVED, "head")))).terms());
        assertEquals(List.of(new ScoreTerm("mergeable", 1.0)), score(p, details(p.id(), null, Mergeable.MERGEABLE,
                ReviewDecision.REVIEW_REQUIRED, List.of())).terms());
        ScannedPr onIce = with(pr(2, "x", List.of("area/mandrel", "Triage/On-Ice"), List.of()), 5, List.of(), NOW, 500);
        assertEquals(List.of(new ScoreTerm("on-hold", -3.0)), score(onIce, plain(onIce)).terms());
    }

    @Test
    void approvedAwaitingMoreNeedsReviewRequired() {
        ScannedPr p = base(1);
        assertEquals(List.of(), score(p, details(p.id(), null, Mergeable.UNKNOWN, ReviewDecision.APPROVED,
                List.of(new OpinionatedReview("a", ReviewState.APPROVED, "head")))).terms());
    }

    @Test
    void small() {
        ScannedPr at200 = with(pr(1, "x", List.of(), List.of()), 5, List.of(), NOW, 195);
        assertEquals(List.of(new ScoreTerm("small", 1.0)), score(at200, plain(at200)).terms());
        ScannedPr at201 = with(pr(1, "x", List.of(), List.of()), 5, List.of(), NOW, 196);
        assertEquals(List.of(), score(at201, plain(at201)).terms());
        assertEquals(List.of(), score(scorer, at200, List.of(LABEL), plain(at200), true).terms());
    }

    @Test
    void ageIsCappedAt30Days() {
        ScannedPr d15 = with(base(1), 5, List.of(), NOW.minusSeconds(86_400L * 15), 500);
        assertEquals(List.of(new ScoreTerm("age", 0.5)), score(d15, plain(d15)).terms());
        ScannedPr d45 = with(base(1), 5, List.of(), NOW.minusSeconds(86_400L * 45), 500);
        assertEquals(List.of(new ScoreTerm("age", 1.0)), score(d45, plain(d45)).terms());
    }

    @Test
    void overridesChangeOnlyTheirTerm() {
        Scorer custom = new Scorer(Weights.of(Map.of("ci-green", 10.0)), List.of(), CLOCK);
        ScannedPr p = base(1);
        PrDetails green = details(p.id(), RollupState.SUCCESS, Mergeable.MERGEABLE, ReviewDecision.REVIEW_REQUIRED, List.of());
        Candidate c = score(custom, p, List.of(LABEL), green, false);
        assertEquals(List.of(new ScoreTerm("ci-green", 10.0), new ScoreTerm("mergeable", 1.0)), c.terms());
        assertEquals(11.0, c.score());
    }

    @Test
    void reviewRequestedRanksHigher() {
        ScannedPr p = base(1);
        ScannedPr q = base(2);
        Candidate requested = score(scorer, p, List.of(Reason.REVIEW_REQUESTED, LABEL), plain(p), false);
        Candidate other = score(scorer, q, List.of(LABEL), plain(q), false);
        assertEquals(4.0, requested.score() - other.score());
        assertEquals(List.of(requested, other), sorted(other, requested));
    }

    @Test
    void greenRanksHigher() {
        ScannedPr p = base(1);
        ScannedPr q = base(2);
        Candidate failing = score(p, details(p.id(), RollupState.FAILURE, Mergeable.UNKNOWN, ReviewDecision.REVIEW_REQUIRED, List.of()));
        Candidate green = score(q, details(q.id(), RollupState.SUCCESS, Mergeable.UNKNOWN, ReviewDecision.REVIEW_REQUIRED, List.of()));
        assertEquals(List.of(green, failing), sorted(failing, green));
    }

    @Test
    void tiesGoToTheOlderThenTheLowerNumber() {
        ScannedPr older = with(base(9), 5, List.of(), NOW.minusSeconds(60), 500);
        ScannedPr newer = base(3);
        ScannedPr newer2 = base(4);
        Candidate a = score(older, plain(older));
        Candidate b = score(newer, plain(newer));
        Candidate c = score(newer2, plain(newer2));
        assertEquals(List.of(a, b, c), sorted(c, b, a));
    }

    @Test
    void ciStates() {
        assertEquals(CiState.GREEN, CiState.of(RollupState.SUCCESS));
        assertEquals(CiState.FAILING, CiState.of(RollupState.FAILURE));
        assertEquals(CiState.FAILING, CiState.of(RollupState.ERROR));
        assertEquals(CiState.PENDING, CiState.of(RollupState.PENDING));
        assertEquals(CiState.PENDING, CiState.of(RollupState.EXPECTED));
        assertEquals(CiState.NONE, CiState.of(null));
    }

    private static List<Candidate> sorted(Candidate... cs) {
        List<Candidate> l = new ArrayList<>(List.of(cs));
        l.sort(Scorer.ORDER);
        return l;
    }

    @Test
    void unknownWeightIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> Weights.of(Map.of("x", 1.0)));
    }
}
