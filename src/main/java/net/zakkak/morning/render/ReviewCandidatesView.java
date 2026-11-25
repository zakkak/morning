package net.zakkak.morning.render;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import net.zakkak.morning.prs.ReviewDecision;
import net.zakkak.morning.reviews.Candidate;
import net.zakkak.morning.reviews.Reason;
import net.zakkak.morning.reviews.ReviewCandidatesReport;

/** The review-candidates report as a table and footer (specs/003-review-candidates/contracts/cli.md). */
final class ReviewCandidatesView {

    static final List<String> HEADERS = List.of("PR", "Title", "Why", "Size", "CI", "Approvals", "Score");
    /** Labelled as LLM output (constitution 1.0.2, Principle II). */
    static final String LLM_HEADER = "LLM note";

    private ReviewCandidatesView() {
    }

    static String heading(ReviewCandidatesReport r) {
        return r.section() + ": " + r.repo() + ", " + r.candidates().size() + " of " + r.scanned() + " open PRs";
    }

    static boolean empty(ReviewCandidatesReport r) {
        return r.candidates().isEmpty();
    }

    static String noCandidates() {
        return "No PRs match the section's interests.";
    }

    /** {@code --explain} was given: some row has a hint (rows below explain-top have none). */
    static boolean explained(ReviewCandidatesReport r) {
        return r.candidates().stream().anyMatch(c -> c.hint() != null);
    }

    static Table table(ReviewCandidatesReport report) {
        boolean explained = explained(report);
        List<String> headers = new ArrayList<>(HEADERS);
        if (explained) {
            headers.add(LLM_HEADER);
        }
        Table table = new Table(headers);
        for (Candidate c : report.candidates()) {
            List<Cell> row = new ArrayList<>(List.of(
                    new Cell("#" + c.pr().number(), c.pr().url()),
                    Cell.of(c.pr().title()),
                    Cell.of(c.reasons().stream().map(Reason::label).collect(Collectors.joining("\n"))),
                    Cell.of(size(c)),
                    Cell.of(c.ci().label()),
                    Cell.of(approvals(c)),
                    Cell.of(score(c.score()))));
            if (explained) {
                row.add(Cell.of(c.hint() == null ? "—" : c.hint().label()));
            }
            table.add(row);
        }
        return table;
    }

    static String size(Candidate c) {
        int files = c.pr().changedFiles();
        if (c.tooBig()) {
            return "too big (" + files + " files)";
        }
        return "+" + c.pr().additions() + " −" + c.pr().deletions() + ", " + files + (files == 1 ? " file" : " files");
    }

    static String approvals(Candidate c) {
        if (c.details().reviewDecision() == ReviewDecision.CHANGES_REQUESTED) {
            return "changes requested";
        }
        if (c.approvals() > 0) {
            return c.approvals() + (c.approvals() == 1 ? " approval" : " approvals");
        }
        return "—";
    }

    static String score(double score) {
        return String.format(Locale.ROOT, "%.1f", score);
    }

    /** Footer lines, each only when non-empty. */
    static List<String> footer(ReviewCandidatesReport r) {
        List<String> out = new ArrayList<>();
        if (r.hiddenReviewed() > 0) {
            out.add("Hidden: " + r.hiddenReviewed() + (r.hiddenReviewed() == 1 ? " PR" : " PRs")
                    + " whose latest commit you already reviewed");
        }
        r.warnings().forEach(w -> out.add("note: " + w));
        CiStatusView.llmLine(r.llm()).ifPresent(out::add);
        return out;
    }
}
