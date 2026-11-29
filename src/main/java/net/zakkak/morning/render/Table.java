package net.zakkak.morning.render;

import java.util.ArrayList;
import java.util.List;

/**
 * A minimal table renderer (architecture.md, "Rendering"): cells wrap to fit the width and rows
 * grow taller; nothing is truncated. Widths are terminal columns ({@link DisplayWidth}), so emoji
 * and CJK text stay aligned; terminals that disagree about some emoji may still misalign.
 */
public final class Table {

    static final String OSC8_START = "\u001b]8;;";
    static final String OSC8_END = "\u001b\\";
    private static final int MIN_COLUMN = 10;
    private static final int MAX_WORD = 40;

    private final List<String> headers;
    private final List<List<Cell>> rows = new ArrayList<>();

    public Table(List<String> headers) {
        this.headers = List.copyOf(headers);
    }

    public Table add(List<Cell> row) {
        if (row.size() != headers.size()) {
            throw new IllegalArgumentException("row has " + row.size() + " cells, expected " + headers.size());
        }
        rows.add(List.copyOf(row));
        return this;
    }

    /** The rows, for tests. */
    List<List<Cell>> rows() {
        return List.copyOf(rows);
    }

    /** Box-drawn table no wider than {@code width} where possible; OSC-8 links when asked; no colour. */
    public String renderBox(int width, boolean links) {
        return renderBox(width, links, false);
    }

    /**
     * Box-drawn table no wider than {@code width} where possible; OSC-8 links and colour (tones and
     * status symbols, 006) when asked. Without colour the output is exactly as before 006.
     */
    public String renderBox(int width, boolean links, boolean colour) {
        List<List<Cell>> shown = colour ? rows.stream().map(r -> r.stream().map(Table::withSymbol).toList()).toList() : rows;
        int[] widths = columnWidths(width, shown);
        StringBuilder out = new StringBuilder();
        border(out, widths, '┌', '┬', '┐');
        List<Cell> headerCells = headers.stream().map(h -> Cell.of(h, Tone.HEADING)).toList();
        line(out, headerCells, widths, false, colour);
        border(out, widths, '├', '┼', '┤');
        for (int r = 0; r < shown.size(); r++) {
            if (r > 0) {
                border(out, widths, '├', '┼', '┤');
            }
            line(out, shown.get(r), widths, links, colour);
        }
        border(out, widths, '└', '┴', '┘');
        return out.toString();
    }

    /** GitHub-flavoured markdown; viewers wrap cells themselves. */
    public String renderMarkdown() {
        StringBuilder out = new StringBuilder("|");
        headers.forEach(h -> out.append(' ').append(escapeMd(h)).append(" |"));
        out.append("\n|");
        headers.forEach(h -> out.append("---|"));
        out.append('\n');
        for (List<Cell> row : rows) {
            out.append('|');
            for (Cell c : row) {
                String[] paragraphs = c.text().split("\n", -1);
                List<String> shown = new ArrayList<>();
                for (int p = 0; p < paragraphs.length; p++) {
                    String text = escapeMd(paragraphs[p]);
                    String url = c.urlOf(p);
                    shown.add(url == null || text.isEmpty() ? text : "[" + text + "](" + url + ")");
                }
                out.append(' ').append(String.join("<br>", shown)).append(" |");
            }
            out.append('\n');
        }
        return out.toString();
    }

    /**
     * Natural widths when they fit. Otherwise shrink the widest column first, in two passes: down
     * to its longest word (capped at {@value #MAX_WORD}) so words stay whole, then down to
     * {@value #MIN_COLUMN}. Below that the table overflows rather than truncating.
     */
    int[] columnWidths(int width) {
        return columnWidths(width, rows);
    }

    /**
     * A status cell's lines with their tone's symbol in front (006 US3). Applied before widths are
     * computed, so the symbol counts towards the column width; empty lines and tones without a
     * symbol are left alone.
     */
    static Cell withSymbol(Cell c) {
        if (!c.status()) {
            return c;
        }
        String[] paragraphs = c.text().split("\n", -1);
        for (int p = 0; p < paragraphs.length; p++) {
            String symbol = c.toneOf(p).symbol();
            if (symbol != null && !paragraphs[p].isBlank()) {
                paragraphs[p] = symbol + " " + paragraphs[p];
            }
        }
        return new Cell(String.join("\n", paragraphs), c.url(), c.lineUrls(), c.tone(), c.lineTones(), true);
    }

    private int[] columnWidths(int width, List<List<Cell>> rows) {
        int n = headers.size();
        int[] natural = new int[n];
        int[] word = new int[n];
        for (int i = 0; i < n; i++) {
            natural[i] = Math.max(1, longestLine(headers.get(i)));
            word[i] = longestWord(headers.get(i));
            for (List<Cell> row : rows) {
                natural[i] = Math.max(natural[i], longestLine(row.get(i).text()));
                word[i] = Math.max(word[i], longestWord(row.get(i).text()));
            }
        }
        int available = width - (3 * n + 1);
        int[] widths = natural.clone();
        int[] keepWords = new int[n];
        int[] floor = new int[n];
        for (int i = 0; i < n; i++) {
            keepWords[i] = Math.min(natural[i], Math.max(MIN_COLUMN, Math.min(word[i], MAX_WORD)));
            floor[i] = Math.min(natural[i], MIN_COLUMN);
        }
        shrink(widths, keepWords, available);
        shrink(widths, floor, available);
        return widths;
    }

    private static void shrink(int[] widths, int[] min, int available) {
        int sum = sum(widths);
        while (sum > available) {
            int widest = -1;
            for (int i = 0; i < widths.length; i++) {
                if (widths[i] > min[i] && (widest < 0 || widths[i] > widths[widest])) {
                    widest = i;
                }
            }
            if (widest < 0) {
                return;
            }
            widths[widest]--;
            sum--;
        }
    }

    private static void border(StringBuilder out, int[] widths, char left, char mid, char right) {
        out.append(left);
        for (int i = 0; i < widths.length; i++) {
            out.append("─".repeat(widths[i] + 2)).append(i == widths.length - 1 ? right : mid);
        }
        out.append('\n');
    }

    /**
     * One table row. Links, then styles, wrap only the visible text of each wrapped line, after its
     * width is known, so neither counts towards widths and a style always ends before the border.
     */
    private static void line(StringBuilder out, List<Cell> cells, int[] widths, boolean links, boolean colour) {
        List<List<String>> wrapped = new ArrayList<>();
        List<List<String>> urls = new ArrayList<>();
        List<List<Tone>> tones = new ArrayList<>();
        int height = 1;
        for (int i = 0; i < cells.size(); i++) {
            List<String> lines = new ArrayList<>();
            List<String> lineUrls = new ArrayList<>();
            List<Tone> lineTones = new ArrayList<>();
            String[] paragraphs = cells.get(i).text().split("\n", -1);
            for (int p = 0; p < paragraphs.length; p++) {
                for (String l : wrap(paragraphs[p], widths[i])) {
                    lines.add(l);
                    lineUrls.add(cells.get(i).urlOf(p));
                    lineTones.add(cells.get(i).toneOf(p));
                }
            }
            wrapped.add(lines);
            urls.add(lineUrls);
            tones.add(lineTones);
            height = Math.max(height, lines.size());
        }
        for (int l = 0; l < height; l++) {
            out.append('│');
            for (int i = 0; i < cells.size(); i++) {
                List<String> lines = wrapped.get(i);
                String text = l < lines.size() ? lines.get(l) : "";
                String url = l < lines.size() ? urls.get(i).get(l) : null;
                String shown = links && url != null && !text.isEmpty() ? OSC8_START + url + OSC8_END + text + OSC8_START + OSC8_END
                        : text;
                if (colour && l < lines.size()) {
                    shown = tones.get(i).get(l).apply(shown);
                }
                out.append(' ').append(shown).append(" ".repeat(Math.max(0, widths[i] - length(text)))).append(" │");
            }
            out.append('\n');
        }
    }

    /** Greedy word wrap; words longer than the width are split, at punctuation where possible. Explicit newlines are kept. */
    static List<String> wrap(String text, int width) {
        List<String> lines = new ArrayList<>();
        for (String paragraph : text.split("\n", -1)) {
            StringBuilder current = new StringBuilder();
            for (String word : paragraph.trim().split("\\s+")) {
                if (word.isEmpty()) {
                    continue;
                }
                while (length(word) > width) {
                    if (!current.isEmpty()) {
                        lines.add(current.toString());
                        current.setLength(0);
                    }
                    int cut = breakPoint(word, width);
                    lines.add(word.substring(0, cut));
                    word = word.substring(cut);
                }
                if (current.isEmpty()) {
                    current.append(word);
                } else if (length(current) + 1 + length(word) <= width) {
                    current.append(' ').append(word);
                } else {
                    lines.add(current.toString());
                    current.setLength(0);
                    current.append(word);
                }
            }
            lines.add(current.toString());
        }
        return lines;
    }

    /**
     * Split after the last '/', '-', ',', '#' or '.' that fits, else at the width; never inside a
     * grapheme cluster ({@link DisplayWidth#fit}).
     */
    private static int breakPoint(String word, int width) {
        int hard = DisplayWidth.fit(word, width);
        for (int i = hard; i > hard / 3; i--) {
            if ("/-,#.".indexOf(word.charAt(i - 1)) >= 0 && !continues(word, i)) {
                return i;
            }
        }
        return hard;
    }

    /** Whether the character at {@code i} belongs to the cluster before it (a mark or a joiner). */
    private static boolean continues(String word, int i) {
        if (i >= word.length()) {
            return false;
        }
        int type = Character.getType(word.codePointAt(i));
        return type == Character.NON_SPACING_MARK || type == Character.ENCLOSING_MARK || type == Character.FORMAT;
    }

    private static int longestLine(String text) {
        int max = 0;
        for (String line : text.split("\n", -1)) {
            max = Math.max(max, length(line.trim()));
        }
        return max;
    }

    private static int longestWord(String text) {
        int max = 0;
        for (String w : text.split("\\s+")) {
            max = Math.max(max, length(w));
        }
        return max;
    }

    static int length(CharSequence s) {
        return DisplayWidth.of(s);
    }

    private static int sum(int[] values) {
        int s = 0;
        for (int v : values) {
            s += v;
        }
        return s;
    }

    private static String escapeMd(String s) {
        return s.replace("\\", "\\\\").replace("|", "\\|");
    }
}
