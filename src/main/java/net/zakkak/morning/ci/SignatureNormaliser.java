package net.zakkak.morning.ci;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * A failure signature from the excerpt's marker lines (research R5): volatile parts (times,
 * durations, hashes, IDs, ports, paths) become placeholders, then the sorted, de-duplicated lines
 * are hashed. The same failure on another day, run or branch gets the same hash.
 */
public final class SignatureNormaliser {

    /** @param lines the normalised lines that were hashed */
    public record Signature(String hash, List<String> lines) {
    }

    private static final Pattern EXIT_CODE_ONLY = Pattern.compile("^##\\[error\\]Process completed with exit code \\d+\\.?$");
    private static final List<Rule> RULES = List.of(
            new Rule("\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}(:\\d{2}([.,]\\d+)?)?Z?", "<time>"),
            new Rule("Time elapsed: [\\d.,]+ ?m?s", "Time elapsed: <t>"),
            new Rule("\\[ *\\d+(:\\d+)* ?(min|s|h)\\]", "[<t>]"),
            new Rule("\\[ *[\\d.,]+ ?m?s\\]", "[<t>]"),
            new Rule("\\b\\d+m \\d+s\\b", "<t>"),
            new Rule("\\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\\b", "<uuid>"),
            new Rule("(?:[A-Za-z]:)?(?:/[\\w.@+~-]+){2,}/([\\w.@+~-]+)", ".../$1"),
            new Rule("\\b(localhost|(\\d{1,3}\\.){3}\\d{1,3}):\\d+", "$1:<port>"),
            new Rule("\\b(?=[0-9a-fA-F]*[a-fA-F])(?=[0-9a-fA-F]*\\d)[0-9a-fA-F]{7,}\\b", "<hex>"),
            new Rule("\\b\\d{4,}\\b", "<n>"),
            new Rule("\\s+", " "));

    private record Rule(Pattern pattern, String replacement) {
        Rule(String regex, String replacement) {
            this(Pattern.compile(regex), replacement);
        }
    }

    private SignatureNormaliser() {
    }

    static String normalise(String line) {
        String s = LogExcerpter.clean(line);
        for (Rule r : RULES) {
            s = r.pattern().matcher(s).replaceAll(r.replacement());
        }
        return s.strip();
    }

    /** @param matchedLines {@link LogExcerpter.Excerpt#matchedLines()} */
    public static Signature of(List<String> matchedLines) {
        TreeSet<String> set = new TreeSet<>();
        for (String l : matchedLines) {
            String n = normalise(l);
            if (!n.isEmpty()) {
                set.add(n);
            }
        }
        if (set.size() > 1) {
            set.removeIf(l -> EXIT_CODE_ONLY.matcher(l).matches());
        }
        List<String> lines = new ArrayList<>(set);
        return new Signature(sha256(String.join("\n", lines)), lines);
    }

    public static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
