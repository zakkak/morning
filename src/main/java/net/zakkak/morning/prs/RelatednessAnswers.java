package net.zakkak.morning.prs;

import java.util.List;
import java.util.Locale;

import net.zakkak.morning.prs.Relatedness.Confidence;
import net.zakkak.morning.prs.Relatedness.Related;

/** Reads the model's strings leniently (001 research R16, 003 research R11). */
final class RelatednessAnswers {

    static final int MAX_SENTENCES = 2;

    private RelatednessAnswers() {
    }

    /** {@code related}, {@code not related}, {@code unsure} in any case, with spaces, {@code _} or {@code -}; else UNSURE. */
    static Related related(String s) {
        String v = s == null ? "" : s.strip().toLowerCase(Locale.ROOT).replaceAll("[\\s_-]+", " ");
        return switch (v) {
            case "related", "yes" -> Related.RELATED;
            case "not related", "unrelated", "no" -> Related.NOT_RELATED;
            default -> Related.UNSURE;
        };
    }

    /** LOW, MEDIUM or HIGH in any case; anything else ("", "N/A", null) is LOW. */
    static Confidence confidence(String s) {
        String v = s == null ? "" : s.strip().toUpperCase(Locale.ROOT);
        return switch (v) {
            case "HIGH" -> Confidence.HIGH;
            case "MEDIUM" -> Confidence.MEDIUM;
            default -> Confidence.LOW;
        };
    }

    /** At most 2 sentences, on one line. */
    static String reason(String s) {
        if (s == null) {
            return "";
        }
        String text = s.strip().replaceAll("\\s+", " ");
        String[] sentences = text.split("(?<=[.!?])\\s+");
        return sentences.length <= MAX_SENTENCES ? text : String.join(" ", List.of(sentences).subList(0, MAX_SENTENCES));
    }
}
