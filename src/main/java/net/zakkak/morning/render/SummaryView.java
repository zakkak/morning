package net.zakkak.morning.render;

import java.text.NumberFormat;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BinaryOperator;

import net.zakkak.morning.config.SummarySection.Category;
import net.zakkak.morning.summary.Item;
import net.zakkak.morning.summary.Ranked;
import net.zakkak.morning.summary.RunTotal;
import net.zakkak.morning.summary.Source;
import net.zakkak.morning.summary.SummaryReport;

/** The summary (specs/004-daily-summary/contracts/cli.md); shared by the tty and markdown renderers. */
final class SummaryView {

    static final List<String> RULE_HEADERS = List.of("#", "Category", "Item", "Reason");
    /** The ranking and its reasons are LLM output and say so (constitution 1.0.2). */
    static final List<String> RANKED_HEADERS = List.of("#", "Item", "Why (LLM)");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter DAY_TIME = DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneOffset.UTC);

    private SummaryView() {
    }

    /** {@code Summary: from My PRs 08:02, Mandrel CI failed at 08:10 (…); showing 11-24 08:05, …} */
    static String heading(SummaryReport r) {
        List<String> parts = new ArrayList<>();
        for (Source s : r.sources()) {
            parts.add(source(s, r.generatedAt()));
        }
        return "Summary: from " + String.join(", ", parts);
    }

    static String source(Source s, Instant now) {
        if (s.lastError() != null) {
            String failed = s.section() + " failed at " + when(s.lastError().at(), now) + " (" + s.lastError().message() + ")";
            return s.savedAt() == null ? failed + "; no earlier results" : failed + "; showing " + DAY_TIME.format(s.savedAt());
        }
        if (s.savedAt() == null) {
            return s.section() + ": no results yet";
        }
        long days = Duration.between(s.savedAt(), now).toDays();
        return s.section() + " " + when(s.savedAt(), now) + (days >= 1 ? " (" + days + (days == 1 ? " day" : " days") + " old)" : "");
    }

    private static String when(Instant t, Instant now) {
        return t.atZone(ZoneOffset.UTC).toLocalDate().equals(now.atZone(ZoneOffset.UTC).toLocalDate()) ? TIME.format(t)
                : DAY_TIME.format(t);
    }

    static boolean empty(SummaryReport r) {
        return r.items().isEmpty();
    }

    static String nothing() {
        return "Nothing to do.";
    }

    static boolean ranked(SummaryReport r) {
        return !r.ranked().isEmpty();
    }

    static Table table(SummaryReport r) {
        if (ranked(r)) {
            Table t = new Table(RANKED_HEADERS);
            int n = 1;
            for (Ranked x : r.ranked()) {
                t.add(List.of(Cell.of(String.valueOf(n++)), item(x.item()), Cell.of(x.why())));
            }
            return t;
        }
        Table t = new Table(RULE_HEADERS);
        int n = 1;
        for (int i = 0; i < r.items().size(); i++) {
            Item it = r.items().get(i);
            t.add(List.of(Cell.of(String.valueOf(n++)), Cell.of(label(it.category())), item(it), Cell.of(it.reason())));
            boolean lastOfSection = it.category() == Category.REVIEWS && (i + 1 == r.items().size()
                    || !it.section().equals(r.items().get(i + 1).section()));
            if (lastOfSection && r.moreReviews().containsKey(it.section())) {
                t.add(List.of(Cell.of(""), Cell.of(""), Cell.of("and " + r.moreReviews().get(it.section()) + " more in "
                        + it.section()), Cell.of("")));
            }
        }
        return t;
    }

    private static Cell item(Item it) {
        String text = it.title() == null ? it.ref() : it.ref() + " " + it.title();
        return new Cell(text, it.url());
    }

    static String label(Category c) {
        return switch (c) {
            case CHANGES_REQUESTED -> "changes requested";
            case MY_CI_FAILURES -> "my CI failure";
            case NEW_CI_FAILURES -> "new CI failure";
            case NEEDS_OWNER -> "needs owner";
            case REVIEWS -> "review";
        };
    }

    /**
     * Footer lines, each only when non-empty, then the run's LLM total (FR-004).
     *
     * @param link renders (text, url) as a link for the output format
     */
    static List<String> footer(SummaryReport r, BinaryOperator<String> link) {
        List<String> out = new ArrayList<>();
        if (ranked(r)) {
            if (!r.unranked().isEmpty()) {
                List<String> items = new ArrayList<>();
                for (Item it : r.unranked()) {
                    items.add(link.apply(it.ref(), it.url()) + " (" + it.reason() + ")");
                }
                out.add("Not ranked by the LLM: " + String.join(", ", items));
            }
            for (Map.Entry<String, Integer> m : r.moreReviews().entrySet()) {
                out.add("More reviews: " + m.getValue() + " in " + m.getKey());
            }
        }
        if (r.llmState() != null && !ranked(r) && !r.items().isEmpty()) {
            out.add("LLM ranking: " + switch (r.llmState()) {
                case "BUDGET" -> "not analysed (budget)";
                case "LLM_ERROR" -> "not analysed (LLM error)";
                case "UNREADABLE" -> "not analysed (unreadable answer)";
                default -> "not analysed";
            });
        }
        r.warnings().forEach(w -> out.add("note: " + w));
        CiStatusView.llmLine(r.llm()).ifPresent(out::add);
        out.add(total(r.runTotal()));
        return out;
    }

    static String total(RunTotal t) {
        NumberFormat n = NumberFormat.getIntegerInstance(Locale.ROOT);
        n.setGroupingUsed(true);
        return "LLM total: " + t.calls() + (t.calls() == 1 ? " call" : " calls") + " (" + t.cachedHits() + " cached); "
                + n.format(t.inputTokens()) + " input / " + n.format(t.outputTokens()) + " output tokens";
    }
}
