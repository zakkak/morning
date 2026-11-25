package net.zakkak.morning.render;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import net.zakkak.morning.prs.ReviewDecision;
import net.zakkak.morning.reviews.Candidate;
import net.zakkak.morning.reviews.Hint;
import net.zakkak.morning.reviews.Reason;
import net.zakkak.morning.reviews.ReviewCandidatesReport;
import net.zakkak.morning.reviews.ScoreTerm;

/** The review-candidates report as a table and footer (specs/003-review-candidates/contracts/cli.md). */
final class ReviewCandidatesView {

    static final List<String> HEADERS = List.of("PR", "Title", "Why", "Size", "CI", "Approvals", "Score");
    /** The {@code --explain} column: an LLM summary, labelled as such (constitution 1.0.2), and the computed priority. */
    static final String SUMMARY_HEADER = "Summary";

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
            headers.add(SUMMARY_HEADER);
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
                row.add(Cell.of(c.hint() == null ? "—" : summary(c, report.generatedAt())));
            }
            table.add(row);
        }
        return table;
    }

    /** Two lines: the LLM's description, labelled, then the priority from the score terms (never from the LLM). */
    static String summary(Candidate c, Instant now) {
        Hint h = c.hint();
        String what = h.state() == Hint.State.ANALYSED || h.state() == Hint.State.CACHED ? "LLM: " + h.text() : h.label();
        return what + "\nPriority: " + priority(c, now);
    }

    /** The score terms in words, highest contribution first; negative terms last. */
    static String priority(Candidate c, Instant now) {
        List<String> parts = c.terms().stream().sorted(Comparator.comparingDouble(ScoreTerm::value).reversed())
                .map(t -> switch (t.weight()) {
                    case "review-requested" -> "review requested";
                    case "re-review" -> "re-review";
                    case "ci-green" -> "CI green";
                    case "approved-awaiting-more" -> "approved, needs more reviews";
                    case "small" -> "small";
                    case "mergeable" -> "mergeable";
                    case "age" -> "open " + Duration.between(c.pr().createdAt(), now).toDays() + " days";
                    case "on-hold" -> "on hold";
                    default -> t.weight();
                }).toList();
        return parts.isEmpty() ? "none" : String.join(", ", parts);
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
