package net.zakkak.morning.render;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A table cell. Text may contain {@code \n} for separate lines. Links and tones are applied at
 * render time (OSC-8 and colour on a TTY, a markdown link otherwise), so they never affect the
 * width calculation.
 *
 * @param url       a link for the whole cell, or null
 * @param lineUrls  one link (or null) per {@code \n}-separated line; used instead of {@code url}
 *                  when not empty
 * @param tone      the whole cell's tone (006)
 * @param lineTones one tone per line; used instead of {@code tone} when not empty; lines past its
 *                  end are {@link Tone#DEFAULT}
 * @param status    a status cell: with colour on, its lines start with their tone's symbol
 */
public record Cell(String text, String url, List<String> lineUrls, Tone tone, List<Tone> lineTones, boolean status) {
    public Cell {
        text = text == null ? "" : text;
        lineUrls = lineUrls == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(lineUrls));
        tone = tone == null ? Tone.DEFAULT : tone;
        lineTones = lineTones == null ? List.of()
                : lineTones.stream().map(t -> t == null ? Tone.DEFAULT : t).toList();
    }

    public Cell(String text, String url, List<String> lineUrls) {
        this(text, url, lineUrls, Tone.DEFAULT, List.of(), false);
    }

    public Cell(String text, String url) {
        this(text, url, List.of());
    }

    public static Cell of(String text) {
        return new Cell(text, null);
    }

    public static Cell of(String text, Tone tone) {
        return new Cell(text, null, List.of(), tone, List.of(), false);
    }

    /** A status cell (006 contracts/tty-output.md, "Status"). */
    public static Cell status(String text, Tone tone) {
        return new Cell(text, null, List.of(), tone, List.of(), true);
    }

    /** One line per entry, each with its own link (null for none). */
    public static Cell lines(List<String> texts, List<String> urls) {
        if (texts.size() != urls.size()) {
            throw new IllegalArgumentException("texts and urls differ in size");
        }
        return new Cell(String.join("\n", texts), null, urls);
    }

    /** One line per entry, each with its own link and tone. */
    public static Cell lines(List<String> texts, List<String> urls, List<Tone> tones) {
        if (texts.size() != urls.size() || texts.size() != tones.size()) {
            throw new IllegalArgumentException("texts, urls and tones differ in size");
        }
        return new Cell(String.join("\n", texts), null, urls, Tone.DEFAULT, tones, false);
    }

    /** This cell with per-line tones (one per line of {@code text}). */
    public Cell withLineTones(List<Tone> tones) {
        return new Cell(text, url, lineUrls, tone, tones, status);
    }

    /** This cell as a status cell. */
    public Cell asStatus() {
        return new Cell(text, url, lineUrls, tone, lineTones, true);
    }

    /** The link of line {@code paragraph} (0-based, split on {@code \n}). */
    String urlOf(int paragraph) {
        if (lineUrls.isEmpty()) {
            return url;
        }
        return paragraph < lineUrls.size() ? lineUrls.get(paragraph) : null;
    }

    /** The tone of line {@code paragraph} (0-based, split on {@code \n}). */
    Tone toneOf(int paragraph) {
        if (lineTones.isEmpty()) {
            return tone;
        }
        return paragraph < lineTones.size() ? lineTones.get(paragraph) : Tone.DEFAULT;
    }
}
