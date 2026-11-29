package net.zakkak.morning.render;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Terminal columns of text, per extended grapheme cluster (006 research R5): 0 for a cluster
 * without a visible base (combining marks, format and control characters), 2 for emoji and East
 * Asian wide or fullwidth characters, else 1. JDK only; terminals that disagree about some emoji
 * may still misalign.
 */
public final class DisplayWidth {

    private static final Pattern CLUSTER = Pattern.compile("\\X");
    private static final int VS16 = 0xFE0F;

    /** East Asian Wide and Fullwidth ranges (inclusive pairs). */
    private static final int[] WIDE = {
            0x1100, 0x115F, 0x2E80, 0x303E, 0x3041, 0x33FF, 0x3400, 0x4DBF, 0x4E00, 0x9FFF,
            0xA000, 0xA4CF, 0xAC00, 0xD7A3, 0xF900, 0xFAFF, 0xFE30, 0xFE4F, 0xFF00, 0xFF60,
            0xFFE0, 0xFFE6, 0x20000, 0x2FFFD, 0x30000, 0x3FFFD };

    private DisplayWidth() {
    }

    public static int of(CharSequence text) {
        int width = 0;
        Matcher m = CLUSTER.matcher(text);
        while (m.find()) {
            width += cluster(text, m.start(), m.end());
        }
        return width;
    }

    /**
     * The end index of the longest prefix of {@code text} that ends on a cluster boundary and is at
     * most {@code width} columns wide; at least one cluster, so wrapping always advances.
     */
    public static int fit(CharSequence text, int width) {
        int used = 0;
        int end = 0;
        Matcher m = CLUSTER.matcher(text);
        while (m.find()) {
            int w = cluster(text, m.start(), m.end());
            if (used + w > width && end > 0) {
                break;
            }
            used += w;
            end = m.end();
        }
        return end;
    }

    private static int cluster(CharSequence text, int start, int end) {
        boolean visible = false;
        boolean wide = false;
        int first = -1;
        for (int i = start; i < end;) {
            int cp = Character.codePointAt(text, i);
            i += Character.charCount(cp);
            if (first < 0) {
                first = cp;
            }
            if (Character.isEmojiPresentation(cp) || cp == VS16 && Character.isEmoji(first)) {
                wide = true;
            }
            if (!invisible(cp)) {
                visible = true;
            }
        }
        if (!visible) {
            return 0;
        }
        return wide || inWide(first) ? 2 : 1;
    }

    private static boolean invisible(int cp) {
        int type = Character.getType(cp);
        return type == Character.NON_SPACING_MARK || type == Character.ENCLOSING_MARK || type == Character.FORMAT
                || type == Character.CONTROL;
    }

    private static boolean inWide(int cp) {
        for (int i = 0; i < WIDE.length; i += 2) {
            if (cp >= WIDE[i] && cp <= WIDE[i + 1]) {
                return true;
            }
        }
        return false;
    }
}
