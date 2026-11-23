package net.zakkak.morning.ci;

import java.util.List;
import java.util.regex.Pattern;

/** Config globs: {@code *} matches anything (including {@code /}), {@code ?} one character. */
final class Globs {

    private Globs() {
    }

    static Pattern compile(String glob) {
        StringBuilder re = new StringBuilder();
        for (char c : glob.toCharArray()) {
            switch (c) {
                case '*' -> re.append(".*");
                case '?' -> re.append('.');
                default -> re.append(Pattern.quote(String.valueOf(c)));
            }
        }
        return Pattern.compile(re.toString());
    }

    /** True if {@code globs} is empty, or any glob matches any of the values. */
    static boolean anyMatch(List<String> globs, String... values) {
        if (globs.isEmpty()) {
            return true;
        }
        for (String g : globs) {
            Pattern p = compile(g);
            for (String v : values) {
                if (v != null && p.matcher(v).matches()) {
                    return true;
                }
            }
        }
        return false;
    }
}
