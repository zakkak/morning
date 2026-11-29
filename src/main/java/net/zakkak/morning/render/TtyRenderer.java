package net.zakkak.morning.render;

import net.zakkak.morning.ci.CiStatusReport;
import net.zakkak.morning.prs.MyPrsReport;
import net.zakkak.morning.reviews.ReviewCandidatesReport;
import net.zakkak.morning.summary.SummaryReport;

/** Terminal output: a wrapped box table, with OSC-8 hyperlinks when stdout is a terminal. */
public final class TtyRenderer {
    private TtyRenderer() {
    }

    public static String render(MyPrsReport report, int width, boolean links, boolean colour) {
        StringBuilder out = new StringBuilder(MyPrsView.heading(report)).append('\n');
        if (report.prs().isEmpty()) {
            out.append("No open PRs\n");
        } else {
            out.append(MyPrsView.table(report).renderBox(width, links, colour));
        }
        MyPrsView.footer(report).forEach(l -> out.append(l.text()).append('\n'));
        return out.toString();
    }

    public static String render(CiStatusReport report, int width, boolean links, boolean colour) {
        StringBuilder out = new StringBuilder(CiStatusView.heading(report)).append('\n');
        if (CiStatusView.empty(report)) {
            out.append(CiStatusView.noFailures(report)).append('\n');
        } else {
            out.append(CiStatusView.table(report).renderBox(width, links, colour));
        }
        CiStatusView.footer(report).forEach(l -> out.append(l.text()).append('\n'));
        return out.toString();
    }

    public static String render(ReviewCandidatesReport report, int width, boolean links, boolean colour) {
        StringBuilder out = new StringBuilder(ReviewCandidatesView.heading(report)).append('\n');
        if (ReviewCandidatesView.empty(report)) {
            out.append(ReviewCandidatesView.noCandidates()).append('\n');
        } else {
            out.append(ReviewCandidatesView.table(report).renderBox(width, links, colour));
        }
        ReviewCandidatesView.footer(report, (text, url) -> links ? Table.OSC8_START + url + Table.OSC8_END + text
                + Table.OSC8_START + Table.OSC8_END : text).forEach(l -> out.append(l.text()).append('\n'));
        return out.toString();
    }

    public static String render(SummaryReport report, int width, boolean links, boolean colour) {
        StringBuilder out = new StringBuilder(SummaryView.heading(report)).append('\n');
        if (SummaryView.empty(report)) {
            out.append(SummaryView.nothing()).append('\n');
        } else {
            out.append(SummaryView.table(report).renderBox(width, links, colour));
        }
        SummaryView.footer(report, (text, url) -> links && url != null ? Table.OSC8_START + url + Table.OSC8_END + text
                + Table.OSC8_START + Table.OSC8_END : text).forEach(l -> out.append(l.text()).append('\n'));
        return out.toString();
    }
}
