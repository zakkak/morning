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
import net.zakkak.morning.ci.KnownIssueStatus;
import net.zakkak.morning.ci.Novelty;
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
                List<Tone> statusTones = new ArrayList<>();
                for (TrackedIssue t : f.tracked()) {
                    issueLines.add(t.ref().toString());
                    issueUrls.add(t.ref().url());
                    statusLines.add("");
                    statusTones.add(Tone.DEFAULT);
                    for (KnownIssue k : t.knownIssues()) {
                        issueLines.add(k.ref().toString());
                        issueUrls.add(k.url());
                        statusLines.add(k.status().label());
                        statusTones.add(statusTone(k.status()));
                    }
                }
                Tone issuesTone = Tone.DEFAULT;
                if (issueLines.isEmpty()) {
                    issueLines.add("none");
                    issueUrls.add(null);
                    issuesTone = Tone.MUTED;
                }
                table.add(List.of(
                        new Cell(g.workflowName() + " / " + g.key().branch() + " / #" + g.latest().number(), g.latest().url()),
                        Cell.of(g.latest().event()),
                        Cell.lines(f.jobs().stream().map(Job::name).toList(), f.jobs().stream().map(Job::url).toList()),
                        Cell.status(f.novelty().label(), noveltyTone(f.novelty())),
                        issuesTone == Tone.MUTED ? Cell.lines(issueLines, issueUrls, List.of(Tone.MUTED))
                                : Cell.lines(issueLines, issueUrls),
                        Cell.of(String.join("\n", statusLines).stripTrailing()).withLineTones(statusTones).asStatus(),
                        Cell.of(rootCause(f.rootCause()), rootCauseTone(f.rootCause()))));
            }
        }
        return table;
    }

    static Tone noveltyTone(Novelty n) {
        return switch (n) {
            case NEW -> Tone.BAD;
            case SEEN_BEFORE_DIFFERENT -> Tone.WARN;
            case SEEN_BEFORE -> Tone.MUTED;
        };
    }

    static Tone statusTone(KnownIssueStatus s) {
        return switch (s) {
            case NEEDS_OWNER -> Tone.BAD;
            case BEING_WORKED_ON, FIX_IN_PROGRESS, PR_OPEN -> Tone.WARN;
            case FIXED, PR_MERGED -> Tone.GOOD;
            case CLOSED_NOT_PLANNED, PR_CLOSED -> Tone.MUTED;
        };
    }

    static Tone rootCauseTone(RootCause r) {
        return r.state() == RootCause.State.ANALYSED ? Tone.DEFAULT : Tone.MUTED;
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
            out.add(new Line("All green: " + r.green().stream().map(g -> g.workflowName() + " (" + g.branch() + ")")
                    .collect(Collectors.joining(", ")), Tone.GOOD));
        }
        if (!r.cancelled().isEmpty()) {
            out.add(new Line("Cancelled: " + r.cancelled().stream().map(CiStatusView::cancelled).collect(Collectors.joining(", ")),
                    Tone.MUTED));
        }
        r.warnings().forEach(w -> out.add(new Line("note: " + w, Tone.WARN)));
        llmLine(r.llm()).map(l -> new Line(l, Tone.MUTED)).ifPresent(out::add);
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
