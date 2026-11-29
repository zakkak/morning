package net.zakkak.morning.render;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BinaryOperator;
import java.util.stream.Collectors;

import net.zakkak.morning.reviews.Blocked;
import net.zakkak.morning.reviews.Candidate;
import net.zakkak.morning.reviews.Reason;
import net.zakkak.morning.reviews.ReviewCandidatesReport;
import net.zakkak.morning.reviews.WhyFacts;

/** The review-candidates report as a table and footer (specs/003-review-candidates/contracts/cli.md). */
final class ReviewCandidatesView {

    static final List<String> HEADERS = List.of("PR", "Title", "Size", "Why", "Matches", "Score");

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

    static Table table(ReviewCandidatesReport report) {
        Table table = new Table(HEADERS);
        for (Candidate c : report.candidates()) {
            table.add(List.of(
                    new Cell("#" + c.pr().number(), c.pr().url()),
                    Cell.of(c.pr().title()),
                    Cell.of(size(c), c.tooBig() ? Tone.WARN : Tone.DEFAULT),
                    Cell.of(why(c)).withLineTones(whyTones(c)),
                    Cell.of(matches(c), matches(c).equals("—") ? Tone.MUTED : Tone.DEFAULT),
                    Cell.of(score(c.score()))));
        }
        return table;
    }

    /** The facts (code), then, with {@code --explain}, the LLM's clause on its own line, labelled. */
    static String why(Candidate c) {
        String facts = WhyFacts.sentence(c.why());
        String llm = c.hint() == null ? "" : c.hint().label();
        return llm.isEmpty() ? facts : facts + "\n" + llm;
    }

    /** The facts line in the default tone, the LLM line (still labelled in text) muted (006). */
    static List<Tone> whyTones(Candidate c) {
        if (c.hint() == null || c.hint().label().isEmpty()) {
            return List.of();
        }
        List<Tone> tones = new java.util.ArrayList<>();
        for (String l : WhyFacts.sentence(c.why()).split("\n", -1)) {
            tones.add(Tone.DEFAULT);
        }
        for (String l : c.hint().label().split("\n", -1)) {
            tones.add(Tone.MUTED);
        }
        return tones;
    }

    /** The interests that made the PR relevant; review requests and re-reviews are in Why. */
    static String matches(Candidate c) {
        String m = c.reasons().stream()
                .filter(r -> r.kind() != Reason.Kind.REVIEW_REQUESTED && r.kind() != Reason.Kind.RE_REVIEW)
                .map(Reason::label).collect(Collectors.joining("\n"));
        return m.isEmpty() ? "—" : m;
    }

    static String size(Candidate c) {
        int files = c.pr().changedFiles();
        if (c.tooBig()) {
            return "too big (" + files + " files)";
        }
        return "+" + c.pr().additions() + " −" + c.pr().deletions() + ", " + files + (files == 1 ? " file" : " files");
    }

    static String score(double score) {
        return String.format(Locale.ROOT, "%.1f", score);
    }

    /**
     * Footer lines, each only when non-empty.
     *
     * @param link renders (text, url) as a link for the output format
     */
    static List<Line> footer(ReviewCandidatesReport r, BinaryOperator<String> link) {
        List<Line> out = new ArrayList<>();
        if (!r.blocked().isEmpty()) {
            List<String> items = new ArrayList<>();
            for (Blocked b : r.blocked()) {
                items.add(link.apply("#" + b.number(), b.url()) + " (" + b.reason() + ")");
            }
            out.add(Line.of("Blocked on their authors: " + String.join(", ", items)));
        }
        r.warnings().forEach(w -> out.add(new Line("note: " + w, Tone.WARN)));
        CiStatusView.llmLine(r.llm()).map(l -> new Line(l, Tone.MUTED)).ifPresent(out::add);
        return out;
    }
}
