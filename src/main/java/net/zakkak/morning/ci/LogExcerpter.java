package net.zakkak.morning.ci;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Cuts the failure-relevant lines out of a job log (research R5). A port of
 * {@code processFailedJob}/{@code getLogArchiveInputStreamFunction} in graalvm/mandrel's
 * {@code .github/quarkus-ecosystem-issue.java} (commit 57979a2): the same markers, with up to 10
 * preceding lines of context like {@code grep -B10} and no duplicates, shrinking the context to
 * fit the size cap. Differences: lines are matched and kept after ANSI escapes and the leading
 * timestamp are removed (coloured {@code [ERROR]} lines would otherwise be missed), and
 * {@code Caused by:} lines and exception headlines are also markers.
 */
public final class LogExcerpter {

    /** About 8k tokens. */
    public static final int MAX_BYTES = 32 * 1024;
    static final int CONTEXT = 10;
    static final String TRUNCATED = "… (excerpt truncated)";

    private static final Pattern ANSI = Pattern.compile("\u001B(\\[[0-9;?]*[ -/]*[@-~]|\\][^\u0007\u001B]*(\u0007|\u001B\\\\))");
    private static final Pattern TIMESTAMP = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?Z ?");
    private static final List<String> STARTS = List.of("Error:", "##[error]", "[ERROR]   ", "[ERROR] Failures",
            "[ERROR] Tests run:");
    private static final List<String> CONTAINS = List.of("FAILURE [", "  Time elapsed: ", "Caused by:");
    private static final Pattern HEADLINE = Pattern.compile("^[\\w$.]+(Exception|Error): ");

    /**
     * @param text         the excerpt, lines joined by {@code \n}
     * @param matchedLines the marker lines only (no context), input to the signature
     */
    public record Excerpt(String text, List<String> matchedLines) {
    }

    private LogExcerpter() {
    }

    /** One log line without ANSI escapes and without the leading timestamp. */
    public static String clean(String line) {
        return TIMESTAMP.matcher(ANSI.matcher(line).replaceAll("")).replaceFirst("");
    }

    static boolean isMarker(String cleaned) {
        for (String s : STARTS) {
            if (cleaned.startsWith(s)) {
                return true;
            }
        }
        for (String c : CONTAINS) {
            if (cleaned.contains(c)) {
                return true;
            }
        }
        return HEADLINE.matcher(cleaned).find();
    }

    public static Excerpt excerpt(String log) {
        List<String> lines = log.lines().map(LogExcerpter::clean).toList();
        List<Integer> markers = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            if (isMarker(lines.get(i))) {
                markers.add(i);
            }
        }
        List<String> matched = markers.stream().map(lines::get).toList();
        for (int context = CONTEXT;; context = context > 5 ? context - 3 : context - 1) {
            String text = render(lines, markers, Math.max(0, context));
            if (text.length() <= MAX_BYTES || context <= 0) {
                return new Excerpt(text.length() <= MAX_BYTES ? text : truncate(text), matched);
            }
        }
    }

    private static String render(List<String> lines, List<Integer> markers, int context) {
        StringBuilder sb = new StringBuilder();
        int lastOutput = -1;
        for (int m : markers) {
            for (int i = Math.max(lastOutput + 1, m - context); i <= m; i++) {
                sb.append(lines.get(i)).append('\n');
            }
            lastOutput = m;
        }
        return sb.toString();
    }

    private static String truncate(String text) {
        int cut = text.lastIndexOf('\n', MAX_BYTES - TRUNCATED.length() - 2);
        return text.substring(0, Math.max(0, cut + 1)) + TRUNCATED + "\n";
    }
}
