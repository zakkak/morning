package net.zakkak.morning.prs;

import static net.zakkak.morning.prs.Fixtures.check;
import static net.zakkak.morning.prs.Fixtures.pr;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

/** FR-004, SC-002; spec 001 US1 scenarios 1–3. */
class PrSorterTest {

    private static CheckFailure failure(FailureClass cls) {
        return new CheckFailure(check("x", Outcome.FAILURE), cls, null);
    }

    @Test
    void groupsThenOldestUpdateFirst() {
        PullRequestStatus changes = PrSorter.analyse(
                pr(1, "2026-11-10T00:00:00Z", ReviewDecision.CHANGES_REQUESTED, Mergeable.MERGEABLE, false), List.of());
        PullRequestStatus ciNew = PrSorter.analyse(pr(2, "2026-11-09T00:00:00Z", null, Mergeable.MERGEABLE, false),
                List.of(failure(FailureClass.NOT_ANALYSED)));
        PullRequestStatus ciOld = PrSorter.analyse(pr(3, "2026-11-01T00:00:00Z", null, Mergeable.MERGEABLE, false),
                List.of(failure(FailureClass.LIKELY_FLAKY)));
        PullRequestStatus unrelated = PrSorter.analyse(pr(4, "2026-10-01T00:00:00Z", null, Mergeable.MERGEABLE, false),
                List.of(failure(FailureClass.UNRELATED_FAILS_ON_BASE)));
        PullRequestStatus elsewhere = PrSorter.analyse(pr(6, "2026-08-01T00:00:00Z", null, Mergeable.MERGEABLE, false),
                List.of(failure(FailureClass.UNRELATED_FAILS_ON_OTHER_PRS)));
        PullRequestStatus green = PrSorter.analyse(pr(5, "2026-09-01T00:00:00Z", null, Mergeable.MERGEABLE, false),
                List.of());

        List<PullRequestStatus> sorted = PrSorter.sort(List.of(green, unrelated, ciNew, changes, ciOld, elsewhere));

        assertEquals(List.of(1, 3, 2, 6, 5, 4), sorted.stream().map(s -> s.pr().number()).toList());
        assertEquals(List.of(PrGroup.CHANGES_REQUESTED, PrGroup.CI_FAILURE, PrGroup.CI_FAILURE, PrGroup.OTHER,
                PrGroup.OTHER, PrGroup.OTHER), sorted.stream().map(PullRequestStatus::group).toList());
    }

    @Test
    void changesRequestedWinsOverCiFailure() {
        PullRequestNode p = pr(1, "2026-11-10T00:00:00Z", ReviewDecision.CHANGES_REQUESTED, Mergeable.MERGEABLE, false);
        assertEquals(PrGroup.CHANGES_REQUESTED, PrSorter.group(p, List.of(failure(FailureClass.NOT_ANALYSED))));
    }

    @Test
    void cancelledChecksDoNotAskToFixCi() {
        assertEquals(List.of(Action.AWAITING_REVIEW),
                PrSorter.actions(pr(7, "2026-11-10T00:00:00Z", ReviewDecision.REVIEW_REQUIRED, Mergeable.MERGEABLE,
                        false, check("c", Outcome.CANCELLED)), List.of()));
    }

    @Test
    void actions() {
        assertEquals(List.of(Action.ADDRESS_REVIEW, Action.FIX_CI, Action.RESOLVE_CONFLICT),
                PrSorter.actions(pr(1, "2026-11-10T00:00:00Z", ReviewDecision.CHANGES_REQUESTED,
                        Mergeable.CONFLICTING, false), List.of(failure(FailureClass.NOT_ANALYSED))));
        assertEquals(List.of(Action.DRAFT, Action.WAIT_FOR_CI),
                PrSorter.actions(pr(2, "2026-11-10T00:00:00Z", ReviewDecision.REVIEW_REQUIRED, Mergeable.UNKNOWN,
                        true, check("b", Outcome.PENDING)), List.of()));
        assertEquals(List.of(Action.AWAITING_REVIEW),
                PrSorter.actions(pr(3, "2026-11-10T00:00:00Z", ReviewDecision.REVIEW_REQUIRED, Mergeable.MERGEABLE,
                        false), List.of()));
        assertEquals(List.of(Action.READY_TO_MERGE),
                PrSorter.actions(pr(4, "2026-11-10T00:00:00Z", ReviewDecision.APPROVED, Mergeable.MERGEABLE, false,
                        check("b", Outcome.SUCCESS)), List.of()));
        assertEquals(List.of(Action.READY_TO_MERGE),
                PrSorter.actions(pr(5, "2026-11-10T00:00:00Z", ReviewDecision.APPROVED, Mergeable.MERGEABLE, false),
                        List.of(failure(FailureClass.UNRELATED_FAILS_ON_BASE))));
        assertEquals(List.of(Action.RERUN_FLAKY),
                PrSorter.actions(pr(6, "2026-11-10T00:00:00Z", ReviewDecision.APPROVED, Mergeable.MERGEABLE, false),
                        List.of(failure(FailureClass.LIKELY_FLAKY))));
    }

    private static CheckFailure verdict(Relatedness.Related related, Relatedness.Confidence confidence) {
        return failure(FailureClass.NOT_ANALYSED).with(null,
                Relatedness.analysed(Relatedness.Source.FRESH, related, confidence, "because"));
    }

    /** US2 scenario 3, research R19. */
    @Test
    void highConfidenceNotRelatedCountsAsUnrelated() {
        PullRequestNode pr = pr(7, "2026-11-01T00:00:00Z", null, Mergeable.MERGEABLE, false);
        PullRequestStatus high = PrSorter.analyse(pr, List.of(verdict(Relatedness.Related.NOT_RELATED, Relatedness.Confidence.HIGH),
                failure(FailureClass.UNRELATED_FAILS_ON_BASE)));
        assertEquals(PrGroup.OTHER, high.group());
        assertEquals(false, high.actions().contains(Action.FIX_CI));

        for (CheckFailure f : List.of(verdict(Relatedness.Related.NOT_RELATED, Relatedness.Confidence.MEDIUM),
                verdict(Relatedness.Related.NOT_RELATED, Relatedness.Confidence.LOW),
                verdict(Relatedness.Related.UNSURE, Relatedness.Confidence.HIGH),
                verdict(Relatedness.Related.RELATED, Relatedness.Confidence.HIGH),
                failure(FailureClass.NOT_ANALYSED).with(null, Relatedness.of(Relatedness.State.NOT_ANALYSED_BUDGET)))) {
            PullRequestStatus s = PrSorter.analyse(pr, List.of(f));
            assertEquals(PrGroup.CI_FAILURE, s.group(), f.verdict().label());
            assertEquals(true, s.actions().contains(Action.FIX_CI), f.verdict().label());
        }
        PullRequestStatus flaky = PrSorter.analyse(pr, List.of(failure(FailureClass.LIKELY_FLAKY)));
        assertEquals(PrGroup.CI_FAILURE, flaky.group());
        assertEquals(true, flaky.actions().contains(Action.RERUN_FLAKY));
    }

    @Test
    void resortMovesAPrOutOfTheCiGroup() {
        PullRequestStatus a = PrSorter.analyse(pr(1, "2026-11-01T00:00:00Z", null, Mergeable.MERGEABLE, false),
                List.of(failure(FailureClass.NOT_ANALYSED)));
        PullRequestStatus b = PrSorter.analyse(pr(2, "2026-11-02T00:00:00Z", null, Mergeable.MERGEABLE, false),
                List.of(failure(FailureClass.NOT_ANALYSED)));
        MyPrsReport report = new MyPrsReport("s", java.time.Instant.EPOCH, PrSorter.sort(List.of(a, b)), 0, List.of());
        PullRequestStatus judged = new PullRequestStatus(a.pr(), a.group(),
                List.of(verdict(Relatedness.Related.NOT_RELATED, Relatedness.Confidence.HIGH)), a.actions());
        MyPrsReport again = PrSorter.resort(report.withPrs(List.of(judged, b)));
        assertEquals(List.of(2, 1), again.prs().stream().map(s -> s.pr().number()).toList());
        assertEquals(PrGroup.OTHER, again.prs().get(1).group());
    }
}
