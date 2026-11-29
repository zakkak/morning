package net.zakkak.morning.render;

import java.text.NumberFormat;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;

import net.zakkak.morning.ci.CiStatusReport;
import net.zakkak.morning.ci.GroupSummary;
import net.zakkak.morning.ci.JobFailure;
import net.zakkak.morning.ci.KnownIssue;
import net.zakkak.morning.ci.RootCause;
import net.zakkak.morning.ci.RunGroup;
import net.zakkak.morning.ci.TrackedIssue;
import net.zakkak.morning.github.actions.Job;
import net.zakkak.morning.llm.LlmUsage;

/** The ci-status report as a table and footer (contracts/cli.md); shared by the tty and markdown renderers. */
final class CiStatusView {

    static final List<String> HEADERS = List.of("Workflow / branch / run", "Event", "Job", "New?", "Tracked/known issues",
            "Known issue status", "Root cause");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'").withZone(ZoneOffset.UTC);

    private CiStatusView() {
    }

    static String heading(CiStatusReport r) {
        return r.section() + ": " + r.repo() + ", runs since " + TIME.format(r.from());
    }

    static boolean empty(CiStatusReport r) {
        return r.groups().isEmpty();
    }

    static String noFailures(CiStatusReport r) {
        return "No failed jobs since " + TIME.format(r.from()) + ".";
    }

    static Table table(CiStatusReport report) {
        Table table = new Table(HEADERS);
        for (RunGroup g : report.groups()) {
            for (JobFailure f : g.failed()) {
                List<String> issueLines = new ArrayList<>();
                List<String> issueUrls = new ArrayList<>();
                List<String> statusLines = new ArrayList<>();
                for (TrackedIssue t : f.tracked()) {
                    issueLines.add(t.ref().toString());
                    issueUrls.add(t.ref().url());
                    statusLines.add("");
                    for (KnownIssue k : t.knownIssues()) {
                        issueLines.add(k.ref().toString());
                        issueUrls.add(k.url());
                        statusLines.add(k.status().label());
                    }
                }
                if (issueLines.isEmpty()) {
                    issueLines.add("none");
                    issueUrls.add(null);
                }
                table.add(List.of(
                        new Cell(g.workflowName() + " / " + g.key().branch() + " / #" + g.latest().number(), g.latest().url()),
                        Cell.of(g.latest().event()),
                        Cell.lines(f.jobs().stream().map(Job::name).toList(), f.jobs().stream().map(Job::url).toList()),
                        Cell.of(f.novelty().label()),
                        Cell.lines(issueLines, issueUrls),
                        Cell.of(String.join("\n", statusLines).stripTrailing()),
                        Cell.of(rootCause(f.rootCause()))));
            }
        }
        return table;
    }

    static String rootCause(RootCause r) {
        if (r.state() != RootCause.State.ANALYSED) {
            return r.state().label();
        }
        String text = "(" + r.confidence().toLowerCase(Locale.ROOT) + ") " + r.text();
        return r.matchedIssue() == null ? text : text + " matches " + r.matchedIssue();
    }

    /** Footer lines, each only when non-empty. */
    static List<Line> footer(CiStatusReport r) {
        List<Line> out = new ArrayList<>();
        if (!r.green().isEmpty()) {
            out.add(Line.of("All green: " + r.green().stream().map(g -> g.workflowName() + " (" + g.branch() + ")")
                    .collect(Collectors.joining(", "))));
        }
        if (!r.cancelled().isEmpty()) {
            out.add(Line.of("Cancelled: " + r.cancelled().stream().map(CiStatusView::cancelled).collect(Collectors.joining(", "))));
        }
        r.warnings().forEach(w -> out.add(Line.of("note: " + w)));
        llmLine(r.llm()).map(Line::of).ifPresent(out::add);
        return out;
    }

    /** The LLM usage footer line, when anything happened (constitution IV); shared with the reviews view. */
    static Optional<String> llmLine(LlmUsage u) {
        if (u == null || u.calls() == 0 && u.cachedHits() == 0 && u.skippedBudget() == 0 && u.error() == null) {
            return Optional.empty();
        }
        NumberFormat n = NumberFormat.getIntegerInstance(Locale.ROOT);
        n.setGroupingUsed(true);
        return Optional.of("LLM: " + u.calls() + (u.calls() == 1 ? " call, " : " calls, ") + u.cachedHits() + " cached, " + u.skippedBudget() + " skipped; "
                + n.format(u.inputTokens()) + " input / " + n.format(u.outputTokens()) + " output tokens");
    }

    private static String cancelled(GroupSummary g) {
        return g.workflowName() + " (" + g.branch() + ", "
                + (g.cancelledJobs() == 0 ? "run cancelled" : g.cancelledJobs() + (g.cancelledJobs() == 1 ? " job" : " jobs") + " cancelled")
                + ")";
    }
}
