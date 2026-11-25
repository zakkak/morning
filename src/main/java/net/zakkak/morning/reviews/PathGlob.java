package net.zakkak.morning.reviews;

import java.util.regex.Pattern;

/**
 * A git-style path glob (research R3): {@code **}{@code /} matches zero or more directories, a
 * trailing {@code /**} everything below, {@code *} anything within one path segment, and
 * {@code ?} one character other than {@code /}. Everything else is literal; matching is
 * case-sensitive. Not {@code ci.Globs}, whose {@code *} also crosses {@code /} (right for job
 * names).
 */
public final class PathGlob {

    private final String glob;
    private final Pattern pattern;

    private PathGlob(String glob, Pattern pattern) {
        this.glob = glob;
        this.pattern = pattern;
    }

    /** @throws IllegalArgumentException for a blank glob */
    public static PathGlob compile(String glob) {
        if (glob == null || glob.isBlank()) {
            throw new IllegalArgumentException("blank glob");
        }
        StringBuilder re = new StringBuilder();
        int i = 0;
        while (i < glob.length()) {
            if (glob.startsWith("**/", i)) {
                re.append("(?:.*/)?");
                i += 3;
            } else if (glob.startsWith("/**", i) && i + 3 == glob.length()) {
                re.append("/.*");
                i += 3;
            } else if (glob.startsWith("**", i)) {
                re.append(".*");
                i += 2;
            } else if (glob.charAt(i) == '*') {
                re.append("[^/]*");
                i++;
            } else if (glob.charAt(i) == '?') {
                re.append("[^/]");
                i++;
            } else {
                re.append(Pattern.quote(String.valueOf(glob.charAt(i))));
                i++;
            }
        }
        return new PathGlob(glob, Pattern.compile(re.toString()));
    }

    public boolean matches(String path) {
        return path != null && pattern.matcher(path).matches();
    }

    public String glob() {
        return glob;
    }

    @Override
    public String toString() {
        return glob;
    }
}
