package net.zakkak.morning.render;

import java.util.ArrayList;
import java.util.List;

/**
 * A table cell. Text may contain {@code \n} for separate lines. Links are applied at render time
 * (OSC-8 on a TTY, a markdown link otherwise), so they never affect the width calculation.
 *
 * @param url      a link for the whole cell, or null
 * @param lineUrls one link (or null) per {@code \n}-separated line; used instead of {@code url}
 *                 when not empty
 */
public record Cell(String text, String url, List<String> lineUrls) {
    public Cell {
        text = text == null ? "" : text;
        lineUrls = lineUrls == null ? List.of() : java.util.Collections.unmodifiableList(new ArrayList<>(lineUrls));
    }

    public Cell(String text, String url) {
        this(text, url, List.of());
    }

    public static Cell of(String text) {
        return new Cell(text, null);
    }

    /** One line per entry, each with its own link (null for none). */
    public static Cell lines(List<String> texts, List<String> urls) {
        if (texts.size() != urls.size()) {
            throw new IllegalArgumentException("texts and urls differ in size");
        }
        return new Cell(String.join("\n", texts), null, urls);
    }

    /** The link of line {@code paragraph} (0-based, split on {@code \n}). */
    String urlOf(int paragraph) {
        if (lineUrls.isEmpty()) {
            return url;
        }
        return paragraph < lineUrls.size() ? lineUrls.get(paragraph) : null;
    }
}
