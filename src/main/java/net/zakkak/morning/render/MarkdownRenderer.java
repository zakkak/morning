package net.zakkak.morning.render;

import java.util.List;

import net.zakkak.morning.ci.CiStatusReport;
import net.zakkak.morning.prs.MyPrsReport;
import net.zakkak.morning.reviews.ReviewCandidatesReport;
import net.zakkak.morning.summary.SummaryReport;

/** {@code --format md}. */
public final class MarkdownRenderer {
    private MarkdownRenderer() {
    }

    public static String render(MyPrsReport report) {
        StringBuilder out = new StringBuilder("## ").append(MyPrsView.heading(report)).append("\n\n");
        if (report.prs().isEmpty()) {
            out.append("No open PRs\n");
        } else {
            out.append(MyPrsView.table(report).renderMarkdown());
        }
        List<String> verdicts = MyPrsView.verdicts(report);
        if (!verdicts.isEmpty()) {
            out.append('\n').append(verdicts.get(0)).append("\n\n");
            verdicts.subList(1, verdicts.size()).forEach(v -> out.append("- ").append(v).append('\n'));
        }
        report.warnings().forEach(w -> out.append("\n> note: ").append(w).append('\n'));
        CiStatusView.llmLine(report.llm()).ifPresent(l -> out.append("\n> ").append(l).append('\n'));
        return out.toString();
    }

    public static String render(CiStatusReport report) {
        StringBuilder out = new StringBuilder("## ").append(CiStatusView.heading(report)).append("\n\n");
        if (CiStatusView.empty(report)) {
            out.append(CiStatusView.noFailures(report)).append('\n');
        } else {
            out.append(CiStatusView.table(report).renderMarkdown());
        }
        List<Line> footer = CiStatusView.footer(report);
        if (!footer.isEmpty()) {
            out.append('\n');
            footer.forEach(l -> out.append("- ").append(l.text()).append('\n'));
        }
        return out.toString();
    }

    public static String render(ReviewCandidatesReport report) {
        StringBuilder out = new StringBuilder("## ").append(ReviewCandidatesView.heading(report)).append("\n\n");
        if (ReviewCandidatesView.empty(report)) {
            out.append(ReviewCandidatesView.noCandidates()).append('\n');
        } else {
            out.append(ReviewCandidatesView.table(report).renderMarkdown());
        }
        List<Line> footer = ReviewCandidatesView.footer(report, (text, url) -> "[" + text + "](" + url + ")");
        if (!footer.isEmpty()) {
            out.append('\n');
            footer.forEach(l -> out.append("- ").append(l.text()).append('\n'));
        }
        return out.toString();
    }

    public static String render(SummaryReport report) {
        StringBuilder out = new StringBuilder("## ").append(SummaryView.heading(report)).append("\n\n");
        if (SummaryView.empty(report)) {
            out.append(SummaryView.nothing()).append('\n');
        } else {
            out.append(SummaryView.table(report).renderMarkdown());
        }
        List<Line> footer = SummaryView.footer(report, (text, url) -> url == null ? text : "[" + text + "](" + url + ")");
        out.append('\n');
        footer.forEach(l -> out.append("- ").append(l.text()).append('\n'));
        return out.toString();
    }
}
