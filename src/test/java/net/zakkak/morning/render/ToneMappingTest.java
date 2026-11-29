package net.zakkak.morning.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import org.junit.jupiter.api.Test;

import net.zakkak.morning.ci.CiStatusReport;
import net.zakkak.morning.ci.GroupKey;
import net.zakkak.morning.ci.GroupSummary;
import net.zakkak.morning.ci.IssueRef;
import net.zakkak.morning.ci.JobFailure;
import net.zakkak.morning.ci.KnownIssue;
import net.zakkak.morning.ci.KnownIssueStatus;
import net.zakkak.morning.ci.Novelty;
import net.zakkak.morning.ci.RootCause;
import net.zakkak.morning.ci.RunGroup;
import net.zakkak.morning.ci.TrackedIssue;
import net.zakkak.morning.config.SummarySection.Category;
import net.zakkak.morning.github.actions.Job;
import net.zakkak.morning.github.actions.WorkflowRun;
import net.zakkak.morning.llm.LlmUsage;
import net.zakkak.morning.prs.Action;
import net.zakkak.morning.prs.CheckContext;
import net.zakkak.morning.prs.CheckFailure;
import net.zakkak.morning.prs.FailureClass;
import net.zakkak.morning.prs.Mergeable;
import net.zakkak.morning.prs.MyPrsReport;
import net.zakkak.morning.prs.Outcome;
import net.zakkak.morning.prs.PullRequestNode;
import net.zakkak.morning.prs.PullRequestStatus;
import net.zakkak.morning.prs.Relatedness;
import net.zakkak.morning.prs.ReviewDecision;
import net.zakkak.morning.summary.Item;
import net.zakkak.morning.summary.RunTotal;
import net.zakkak.morning.summary.SummaryReport;

/** Spec 006 SC-001: every row of contracts/tty-output.md. */
class ToneMappingTest {

    private static final Instant AT = Instant.parse("2026-11-10T00:00:00Z");
    private static final LlmUsage USED = new LlmUsage(1, 0, 0, 10, 2, null);

    private static CheckContext check(Outcome outcome) {
        return new CheckContext("c", CheckContext.Kind.CHECK_RUN, outcome, null, "github-actions", AT);
    }

    private static PullRequestNode pr(ReviewDecision review, Mergeable mergeable, CheckContext... checks) {
        return new PullRequestNode("PR_1", 1, "title", "https://example.com/1", false, mergeable, review, AT,
                "example-org/alpha", "REPO", "main", "REF", "1".repeat(40), null, List.of(checks), false, null);
    }

    @Test
    void myPrsReview() {
        assertEquals(Tone.GOOD, MyPrsView.reviewTone(pr(ReviewDecision.APPROVED, Mergeable.MERGEABLE)));
        assertEquals(Tone.BAD, MyPrsView.reviewTone(pr(ReviewDecision.CHANGES_REQUESTED, Mergeable.MERGEABLE)));
        assertEquals(Tone.WARN, MyPrsView.reviewTone(pr(ReviewDecision.REVIEW_REQUIRED, Mergeable.MERGEABLE)));
        assertEquals(Tone.MUTED, MyPrsView.reviewTone(pr(null, Mergeable.MERGEABLE)));
    }

    @Test
    void myPrsCi() {
        Function<CheckContext[], Tone> tone = c -> MyPrsView.ciTone(pr(null, Mergeable.MERGEABLE, c));
        assertEquals(Tone.BAD, tone.apply(new CheckContext[] { check(Outcome.FAILURE), check(Outcome.PENDING) }));
        assertEquals(Tone.WARN, tone.apply(new CheckContext[] { check(Outcome.PENDING), check(Outcome.CANCELLED) }));
        assertEquals(Tone.GOOD, tone.apply(new CheckContext[] { check(Outcome.SUCCESS) }));
        assertEquals(Tone.MUTED, tone.apply(new CheckContext[] { check(Outcome.SUCCESS), check(Outcome.CANCELLED) }));
        assertEquals(Tone.MUTED, tone.apply(new CheckContext[0]));
    }

    @Test
    void myPrsMergeAndAction() {
        assertEquals(Tone.GOOD, MyPrsView.mergeTone(pr(null, Mergeable.MERGEABLE)));
        assertEquals(Tone.BAD, MyPrsView.mergeTone(pr(null, Mergeable.CONFLICTING)));
        assertEquals(Tone.WARN, MyPrsView.mergeTone(pr(null, Mergeable.UNKNOWN)));
        assertEquals(Tone.GOOD, MyPrsView.actionTone(List.of(Action.READY_TO_MERGE)));
        assertEquals(Tone.MUTED, MyPrsView.actionTone(List.of(Action.DRAFT)));
        assertEquals(Tone.DEFAULT, MyPrsView.actionTone(List.of(Action.FIX_CI, Action.RESOLVE_CONFLICT)));
        assertEquals(Tone.DEFAULT, MyPrsView.actionTone(List.of()));
    }

    @Test
    void myPrsFailingChecks() {
        CheckContext c = check(Outcome.FAILURE);
        Function<Relatedness, Tone> verdict = v -> MyPrsView
                .failureTone(new CheckFailure(c, FailureClass.NOT_ANALYSED, null, null, v));
        assertEquals(Tone.BAD, verdict.apply(Relatedness.analysed(Relatedness.Source.FRESH, Relatedness.Related.RELATED,
                Relatedness.Confidence.HIGH, "r")));
        assertEquals(Tone.WARN, verdict.apply(Relatedness.analysed(Relatedness.Source.FRESH, Relatedness.Related.UNSURE,
                Relatedness.Confidence.LOW, "r")));
        assertEquals(Tone.DEFAULT, verdict.apply(Relatedness.analysed(Relatedness.Source.FRESH,
                Relatedness.Related.NOT_RELATED, Relatedness.Confidence.MEDIUM, "r")));
        assertEquals(Tone.MUTED, verdict.apply(Relatedness.NOT_ANALYSED));
        assertEquals(Tone.DEFAULT, MyPrsView.failureTone(new CheckFailure(c, FailureClass.LIKELY_FLAKY, "e")));
        assertEquals(Tone.DEFAULT, MyPrsView.failureTone(new CheckFailure(c, FailureClass.UNRELATED_FAILS_ON_BASE, "e")));

        List<CheckFailure> failures = List.of(new CheckFailure(c, FailureClass.LIKELY_FLAKY, "e"),
                new CheckFailure(c, FailureClass.NOT_ANALYSED, "e"));
        String text = MyPrsView.failures(failures);
        List<Tone> tones = MyPrsView.failureTones(failures, f -> 0);
        assertEquals(text.split("\n").length, tones.size(), text);
        assertEquals(List.of(Tone.DEFAULT, Tone.MUTED), tones, text);
    }

    @Test
    void myPrsStatusColumnsAndFooter() {
        PullRequestNode node = pr(ReviewDecision.APPROVED, Mergeable.MERGEABLE, check(Outcome.SUCCESS));
        MyPrsReport report = new MyPrsReport("Mine", AT,
                List.of(new PullRequestStatus(node, null, List.of(), List.of(Action.READY_TO_MERGE))),
                1, List.of("a warning"), USED);
        List<Cell> row = MyPrsView.table(report).rows().get(0);
        List<Boolean> status = row.stream().map(Cell::status).toList();
        assertEquals(List.of(false, false, true, true, false, true, false), status, "Review, CI and Merge are status columns");
        List<Line> footer = MyPrsView.footer(report);
        assertEquals(new Line("note: a warning", Tone.WARN), footer.get(0));
        assertEquals(Tone.MUTED, footer.get(1).tone());
        assertTrue(footer.get(1).text().startsWith("LLM: "), footer.toString());
    }

    @Test
    void ciStatusColumns() {
        assertEquals(Tone.BAD, CiStatusView.noveltyTone(Novelty.NEW));
        assertEquals(Tone.WARN, CiStatusView.noveltyTone(Novelty.SEEN_BEFORE_DIFFERENT));
        assertEquals(Tone.MUTED, CiStatusView.noveltyTone(Novelty.SEEN_BEFORE));
        assertEquals(Tone.BAD, CiStatusView.statusTone(KnownIssueStatus.NEEDS_OWNER));
        for (KnownIssueStatus s : List.of(KnownIssueStatus.BEING_WORKED_ON, KnownIssueStatus.FIX_IN_PROGRESS,
                KnownIssueStatus.PR_OPEN)) {
            assertEquals(Tone.WARN, CiStatusView.statusTone(s), s.name());
        }
        assertEquals(Tone.GOOD, CiStatusView.statusTone(KnownIssueStatus.FIXED));
        assertEquals(Tone.GOOD, CiStatusView.statusTone(KnownIssueStatus.PR_MERGED));
        assertEquals(Tone.MUTED, CiStatusView.statusTone(KnownIssueStatus.CLOSED_NOT_PLANNED));
        assertEquals(Tone.MUTED, CiStatusView.statusTone(KnownIssueStatus.PR_CLOSED));
        for (RootCause.State s : RootCause.State.values()) {
            if (s != RootCause.State.ANALYSED) {
                assertEquals(Tone.MUTED, CiStatusView.rootCauseTone(RootCause.of(s)), s.name());
            }
        }
        assertEquals(Tone.DEFAULT, CiStatusView.rootCauseTone(new RootCause(RootCause.State.ANALYSED, null, null, "t", "HIGH")));
    }

    @Test
    void ciStatusFooter() {
        CiStatusReport report = new CiStatusReport("CI", "o/r", AT, AT, AT, List.of(),
                List.of(new GroupSummary("Build", "main", "u", 0)), List.of(new GroupSummary("Nightly", "main", "u", 2)),
                USED, List.of("w"), 0, 0);
        List<Line> footer = CiStatusView.footer(report);
        assertEquals(List.of(Tone.GOOD, Tone.MUTED, Tone.WARN, Tone.MUTED), footer.stream().map(Line::tone).toList(),
                footer.toString());
        assertTrue(footer.get(0).text().startsWith("All green: "), footer.toString());
        assertTrue(footer.get(1).text().startsWith("Cancelled: "), footer.toString());
    }

    @Test
    void summaryCategory() {
        assertEquals(Tone.BAD, SummaryView.tone(Category.CHANGES_REQUESTED));
        assertEquals(Tone.BAD, SummaryView.tone(Category.MY_CI_FAILURES));
        assertEquals(Tone.BAD, SummaryView.tone(Category.NEW_CI_FAILURES));
        assertEquals(Tone.WARN, SummaryView.tone(Category.NEEDS_OWNER));
        assertEquals(Tone.DEFAULT, SummaryView.tone(Category.REVIEWS));
    }

    @Test
    void unknownLinesAreDefault() {
        Cell c = Cell.of("a\nb\nc").withLineTones(List.of(Tone.BAD));
        assertEquals(Tone.BAD, c.toneOf(0));
        assertEquals(Tone.DEFAULT, c.toneOf(2));
        assertFalse(Cell.of("x").status());
    }

    /** Spec 006 US3: New? and Known issue status are the ci-status status columns; known-issue lines get their tones. */
    @Test
    void ciStatusRow() {
        WorkflowRun run = new WorkflowRun(1, 7, 3, "Build",
                ".github/workflows/b.yml", "main", "push", "s", "o/r", "completed", "failure", 1, AT, AT, "u");
        Job job = new Job(5, 1, "test", "failure", "j");
        IssueRef tracking = new IssueRef("o/r", 10);
        KnownIssue known = new KnownIssue(new IssueRef("o/r", 11),
                "k", "t", "issue", "OPEN", null, List.of(), List.of(), KnownIssueStatus.NEEDS_OWNER);
        JobFailure failed = new JobFailure(List.of(job), "test", "test",
                Optional.empty(), Novelty.NEW,
                List.of(new TrackedIssue(tracking, List.of(known))), RootCause.NOT_ANALYSED);
        RunGroup group = new RunGroup("CI", new GroupKey(3, "main"),
                "Build", run, null, List.of(failed), 0, List.of(job));
        CiStatusReport report = new CiStatusReport("CI", "o/r", AT, AT, AT, List.of(group), List.of(), List.of(), null,
                List.of(), 0, 0);
        List<Cell> row = CiStatusView.table(report).rows().get(0);
        assertEquals(List.of(false, false, false, true, false, true, false), row.stream().map(Cell::status).toList());
        assertEquals(Tone.BAD, row.get(3).toneOf(0));
        assertEquals(List.of(Tone.DEFAULT, Tone.BAD), List.of(row.get(5).toneOf(0), row.get(5).toneOf(1)), row.get(5).text());
        assertEquals(Tone.MUTED, row.get(6).toneOf(0));
    }

    /** Spec 006 US3: Category is the summary's status column; the "and N more" row is muted. */
    @Test
    void summaryRows() {
        Item item = new Item("1", Category.REVIEWS, "Reviews", "o/r#1", "u",
                "t", "OPEN", "r");
        SummaryReport report = new SummaryReport("Summary", AT, List.of(),
                List.of(item), Map.of("Reviews", 3), List.of(), List.of(), null, null,
                RunTotal.NONE, List.of());
        List<List<Cell>> rows = SummaryView.table(report).rows();
        assertEquals(List.of(false, true, false, false), rows.get(0).stream().map(Cell::status).toList());
        assertEquals(Tone.MUTED, rows.get(1).get(2).tone(), rows.get(1).get(2).text());
        List<Line> footer = SummaryView.footer(report, (text, url) -> text);
        assertEquals(Tone.MUTED, footer.get(footer.size() - 1).tone(), "run total");
    }
}
