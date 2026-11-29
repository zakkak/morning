package net.zakkak.morning.render;

import java.util.List;
import java.util.function.BinaryOperator;

import net.zakkak.morning.ci.CiStatusReport;
import net.zakkak.morning.prs.MyPrsReport;
import net.zakkak.morning.reviews.ReviewCandidatesReport;
import net.zakkak.morning.summary.SummaryReport;

/**
 * Terminal output: a wrapped box table, with OSC-8 hyperlinks when stdout is a terminal, and
 * colours and status symbols when colour is on (006 contracts/tty-output.md).
 */
public final class TtyRenderer {
    private TtyRenderer() {
    }

    public static String render(MyPrsReport report, int width, boolean links, boolean colour) {
        StringBuilder out = heading(MyPrsView.heading(report), colour);
        if (report.prs().isEmpty()) {
            line(out, "No open PRs", Tone.GOOD, colour);
        } else {
            out.append(MyPrsView.table(report).renderBox(width, links, colour));
        }
        footer(out, MyPrsView.footer(report), colour);
        return out.toString();
    }

    public static String render(CiStatusReport report, int width, boolean links, boolean colour) {
        StringBuilder out = heading(CiStatusView.heading(report), colour);
        if (CiStatusView.empty(report)) {
            line(out, CiStatusView.noFailures(report), Tone.GOOD, colour);
        } else {
            out.append(CiStatusView.table(report).renderBox(width, links, colour));
        }
        footer(out, CiStatusView.footer(report), colour);
        return out.toString();
    }

    public static String render(ReviewCandidatesReport report, int width, boolean links, boolean colour) {
        StringBuilder out = heading(ReviewCandidatesView.heading(report), colour);
        if (ReviewCandidatesView.empty(report)) {
            line(out, ReviewCandidatesView.noCandidates(), Tone.MUTED, colour);
        } else {
            out.append(ReviewCandidatesView.table(report).renderBox(width, links, colour));
        }
        footer(out, ReviewCandidatesView.footer(report, link(links, false)), colour);
        return out.toString();
    }

    public static String render(SummaryReport report, int width, boolean links, boolean colour) {
        StringBuilder out = heading(SummaryView.heading(report), colour);
        if (SummaryView.empty(report)) {
            line(out, SummaryView.nothing(), Tone.GOOD, colour);
        } else {
            out.append(SummaryView.table(report).renderBox(width, links, colour));
        }
        footer(out, SummaryView.footer(report, link(links, true)), colour);
        return out.toString();
    }

    private static BinaryOperator<String> link(boolean links, boolean nullable) {
        return (text, url) -> links && (!nullable || url != null)
                ? Table.OSC8_START + url + Table.OSC8_END + text + Table.OSC8_START + Table.OSC8_END
                : text;
    }

    private static StringBuilder heading(String text, boolean colour) {
        return line(new StringBuilder(), text, Tone.HEADING, colour);
    }

    private static StringBuilder line(StringBuilder out, String text, Tone tone, boolean colour) {
        return out.append(colour ? tone.apply(text) : text).append('\n');
    }

    private static void footer(StringBuilder out, List<Line> lines, boolean colour) {
        lines.forEach(l -> line(out, l.text(), l.tone(), colour));
    }
}
