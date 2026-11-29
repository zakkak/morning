package net.zakkak.morning.render;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import net.zakkak.morning.prs.Action;
import net.zakkak.morning.prs.CheckFailure;
import net.zakkak.morning.prs.FailureClass;
import net.zakkak.morning.prs.MyPrsReport;
import net.zakkak.morning.prs.Outcome;
import net.zakkak.morning.prs.PullRequestNode;
import net.zakkak.morning.prs.PullRequestStatus;

/** The my-prs report as a table; shared by the tty and markdown renderers. */
final class MyPrsView {

    static final int NAMES_PER_CLASS = 3;
    static final List<String> HEADERS = List.of("PR", "Title", "Review", "CI", "Failing checks", "Merge", "Action");

    private MyPrsView() {
    }

    static Table table(MyPrsReport report) {
        Table table = new Table(HEADERS);
        Map<CheckFailure, Integer> refs = refs(report);
        for (PullRequestStatus s : report.prs()) {
            PullRequestNode pr = s.pr();
            table.add(List.of(
                    new Cell(pr.repo() + "#" + pr.number(), pr.url()),
                    Cell.of(pr.title()),
                    Cell.status(review(pr), reviewTone(pr)),
                    Cell.status(ci(pr), ciTone(pr)),
                    Cell.of(failures(s.failures(), f -> refs.getOrDefault(f, 0)))
                            .withLineTones(failureTones(s.failures(), f -> refs.getOrDefault(f, 0))),
                    Cell.status(merge(pr), mergeTone(pr)),
                    Cell.of(s.actions().stream().map(Action::label).collect(Collectors.joining(", ")), actionTone(s.actions()))));
        }
        return table;
    }

    static String heading(MyPrsReport report) {
        int n = report.prs().size();
        return report.section() + " (" + n + " open)";
    }

    private static String review(PullRequestNode pr) {
        if (pr.reviewDecision() == null) {
            return "—";
        }
        return switch (pr.reviewDecision()) {
            case APPROVED -> "approved";
            case CHANGES_REQUESTED -> "changes requested";
            case REVIEW_REQUIRED -> "review required";
        };
    }

    static Tone reviewTone(PullRequestNode pr) {
        if (pr.reviewDecision() == null) {
            return Tone.MUTED;
        }
        return switch (pr.reviewDecision()) {
            case APPROVED -> Tone.GOOD;
            case CHANGES_REQUESTED -> Tone.BAD;
            case REVIEW_REQUIRED -> Tone.WARN;
        };
    }

    static Tone ciTone(PullRequestNode pr) {
        if (has(pr, Outcome.FAILURE)) {
            return Tone.BAD;
        }
        if (has(pr, Outcome.PENDING)) {
            return Tone.WARN;
        }
        return pr.checks().isEmpty() || has(pr, Outcome.CANCELLED) ? Tone.MUTED : Tone.GOOD;
    }

    private static boolean has(PullRequestNode pr, Outcome outcome) {
        return pr.checks().stream().anyMatch(c -> c.outcome() == outcome);
    }

    static Tone mergeTone(PullRequestNode pr) {
        return switch (pr.mergeable()) {
            case MERGEABLE -> Tone.GOOD;
            case CONFLICTING -> Tone.BAD;
            case UNKNOWN -> Tone.WARN;
        };
    }

    static Tone actionTone(List<Action> actions) {
        if (actions.equals(List.of(Action.READY_TO_MERGE))) {
            return Tone.GOOD;
        }
        return actions.equals(List.of(Action.DRAFT)) ? Tone.MUTED : Tone.DEFAULT;
    }

    private static String ci(PullRequestNode pr) {
        if (pr.checks().isEmpty()) {
            return "none";
        }
        List<String> parts = new ArrayList<>();
        count(pr, Outcome.FAILURE, "failing", parts);
        count(pr, Outcome.CANCELLED, "cancelled", parts);
        count(pr, Outcome.PENDING, "pending", parts);
        return parts.isEmpty() ? "passing" : String.join(", ", parts);
    }

    private static void count(PullRequestNode pr, Outcome outcome, String label, List<String> parts) {
        long n = pr.checks().stream().filter(c -> c.outcome() == outcome).count();
        if (n > 0) {
            parts.add(n + " " + label);
        }
    }

    /**
     * One line per class, or per verdict for checks the rules left unclassified (US2), at most
     * {@value #NAMES_PER_CLASS} check names each; JSON has them all.
     */
    static String failures(List<CheckFailure> failures) {
        return failures(failures, f -> 0);
    }

    static String failures(List<CheckFailure> failures, java.util.function.ToIntFunction<CheckFailure> ref) {
        List<String> lines = new ArrayList<>();
        byLabel(failures, ref).forEach((label, group) -> {
            List<String> names = group.stream().map(f -> f.check().name()).toList();
            String shown = String.join("; ", names.subList(0, Math.min(NAMES_PER_CLASS, names.size())));
            String more = names.size() > NAMES_PER_CLASS ? " (+" + (names.size() - NAMES_PER_CLASS) + " more)" : "";
            lines.add(label + ": " + shown + more);
        });
        return String.join("\n", lines);
    }

    /** One tone per line of {@link #failures}: the group's verdict, if the rules left it to the LLM (006). */
    static List<Tone> failureTones(List<CheckFailure> failures, java.util.function.ToIntFunction<CheckFailure> ref) {
        return byLabel(failures, ref).values().stream().map(group -> failureTone(group.get(0))).toList();
    }

    static Tone failureTone(CheckFailure f) {
        if (f.failureClass() != FailureClass.NOT_ANALYSED) {
            return Tone.DEFAULT;
        }
        if (!f.verdict().analysed()) {
            return Tone.MUTED;
        }
        return switch (f.verdict().related()) {
            case RELATED -> Tone.BAD;
            case UNSURE -> Tone.WARN;
            case NOT_RELATED -> Tone.DEFAULT;
        };
    }

    private static Map<String, List<CheckFailure>> byLabel(List<CheckFailure> failures,
            java.util.function.ToIntFunction<CheckFailure> ref) {
        List<CheckFailure> ordered = new ArrayList<>(failures);
        ordered.sort(java.util.Comparator.comparingInt(f -> f.failureClass().ordinal()));
        Map<String, List<CheckFailure>> byLabel = new LinkedHashMap<>();
        for (CheckFailure f : ordered) {
            byLabel.computeIfAbsent(label(f, ref.applyAsInt(f)), k -> new ArrayList<>()).add(f);
        }
        return byLabel;
    }

    /** A rule's class, else the verdict, with its number in the {@code Verdicts (LLM):} list. */
    private static String label(CheckFailure f, int ref) {
        if (f.failureClass() != FailureClass.NOT_ANALYSED) {
            return f.failureClass().label();
        }
        return f.verdict().label() + (ref > 0 ? " [" + ref + "]" : "");
    }

    /**
     * Numbers for the analysed verdicts, in table order: one per (PR, signature), so checks that
     * share a signature share the number (FR-009).
     */
    static Map<CheckFailure, Integer> refs(MyPrsReport report) {
        Map<CheckFailure, Integer> out = new java.util.IdentityHashMap<>();
        Map<String, Integer> byKey = new LinkedHashMap<>();
        for (PullRequestStatus s : report.prs()) {
            for (CheckFailure f : s.failures()) {
                if (f.failureClass() == FailureClass.NOT_ANALYSED && f.verdict().analysed() && f.signature() != null) {
                    String key = s.pr().id() + "\u0000" + f.signature().hash();
                    out.put(f, byKey.computeIfAbsent(key, k -> byKey.size() + 1));
                }
            }
        }
        return out;
    }

    /** {@code Verdicts (LLM):} and its entries, then notes, then the LLM line (contracts/cli.md). */
    static List<Line> footer(MyPrsReport report) {
        List<Line> out = new ArrayList<>(verdicts(report).stream().map(Line::of).toList());
        report.warnings().forEach(w -> out.add(new Line("note: " + w, Tone.WARN)));
        CiStatusView.llmLine(report.llm()).map(l -> new Line(l, Tone.MUTED)).ifPresent(out::add);
        return out;
    }

    static List<String> verdicts(MyPrsReport report) {
        Map<CheckFailure, Integer> refs = refs(report);
        Map<Integer, String> entries = new java.util.TreeMap<>();
        Map<Integer, Integer> counts = new HashMap<>();
        Map<Integer, PullRequestStatus> owners = new HashMap<>();
        Map<Integer, CheckFailure> firsts = new HashMap<>();
        for (PullRequestStatus s : report.prs()) {
            for (CheckFailure f : s.failures()) {
                Integer n = refs.get(f);
                if (n != null) {
                    counts.merge(n, 1, Integer::sum);
                    owners.putIfAbsent(n, s);
                    firsts.putIfAbsent(n, f);
                }
            }
        }
        for (Map.Entry<Integer, CheckFailure> e : firsts.entrySet()) {
            int n = e.getKey();
            PullRequestNode pr = owners.get(n).pr();
            int k = counts.get(n);
            String reason = e.getValue().verdict().reason();
            entries.put(n, "[" + n + "] " + pr.repo() + "#" + pr.number() + ", " + k + (k == 1 ? " check" : " checks") + ": "
                    + e.getValue().verdict().label() + "." + (reason == null || reason.isBlank() ? "" : " " + reason));
        }
        if (entries.isEmpty()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        out.add("Verdicts (LLM):");
        out.addAll(entries.values());
        return out;
    }

    private static String merge(PullRequestNode pr) {
        return switch (pr.mergeable()) {
            case MERGEABLE -> "ok";
            case CONFLICTING -> "conflict";
            case UNKNOWN -> "?";
        };
    }
}
