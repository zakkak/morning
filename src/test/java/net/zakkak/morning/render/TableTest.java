package net.zakkak.morning.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

/** Spec 001 US1 scenario 5: cells wrap, rows grow, nothing is truncated. */
class TableTest {

    private static final String LONG_TITLE = "Record native-image builder in embedded CycloneDX SBOM so that reviewers can tell";

    private static Table sample() {
        return new Table(List.of("PR", "Title", "CI"))
                .add(List.of(new Cell("quarkusio/quarkus#56633", "https://github.com/quarkusio/quarkus/pull/56633"),
                        Cell.of(LONG_TITLE), Cell.of("passing")))
                .add(List.of(Cell.of("a/b#1"), Cell.of("short"), Cell.of("2 failing")));
    }

    private static String strip(String s) {
        return s.replaceAll("\u001b]8;;[^\u001b]*\u001b\\\\", "");
    }

    @Test
    void wrapsToWidthWithoutLosingText() {
        for (int width : new int[] { 40, 60, 80, 200 }) {
            String out = strip(sample().renderBox(width, true));
            for (String line : out.split("\n")) {
                assertTrue(Table.length(line) <= width, width + ": " + line);
            }
            StringBuilder titleColumn = new StringBuilder();
            for (String line : out.split("\n")) {
                String[] cells = line.split("│");
                if (cells.length > 2) {
                    titleColumn.append(cells[2].trim());
                }
            }
            String flat = titleColumn.toString().replace(" ", "");
            assertTrue(flat.contains(LONG_TITLE.replace(" ", "")), width + ": text lost or reordered\n" + out);
        }
    }

    @Test
    void naturalWidthWhenItFits() {
        String out = sample().renderBox(200, false);
        assertTrue(out.contains(LONG_TITLE), out);
        assertEquals(7, out.split("\n").length); // top, header, separator, row, separator, row, bottom
    }

    @Test
    void osc8LinksDoNotCountTowardsWidth() {
        String withLinks = sample().renderBox(60, true);
        String without = sample().renderBox(60, false);
        assertTrue(withLinks.contains(Table.OSC8_START + "https://github.com/quarkusio/quarkus/pull/56633"));
        assertEquals(without, strip(withLinks));
    }

    @Test
    void longWordsSplitAtPunctuation() {
        assertEquals(List.of("graalvm/", "graalvm-", "jdk21u"), Table.wrap("graalvm/graalvm-jdk21u", 9));
        assertEquals(List.of("abcdefgh", "ij"), Table.wrap("abcdefghij", 8));
        assertEquals(List.of("one", "two"), Table.wrap("one\ntwo", 20));
    }

    @Test
    void markdownLinksAndEscapes() {
        String md = new Table(List.of("PR", "Title")).add(List.of(new Cell("a/b#1", "https://x/1"), Cell.of("a | b\nc")))
                .renderMarkdown();
        assertTrue(md.contains("| [a/b#1](https://x/1) | a \\| b<br>c |"), md);
    }

    private static Table wide() {
        return new Table(List.of("PR", "Title", "CI"))
                .add(List.of(Cell.of("a/b#1"), Cell.of("日本語のタイトル Fix 🐛 in ✅ checks"), Cell.of("passing")))
                .add(List.of(Cell.of("a/b#2"), Cell.of("e\u0301te\u0301 👨‍👩‍👧 " + "日".repeat(50)), Cell.of("✗ 2 failing")))
                .add(List.of(Cell.of("a/b#3"), Cell.of("plain"), Cell.of("⚠️ pending")));
    }

    /** Spec 006 US4, SC-003: wide and zero-width characters keep every line equally wide. */
    @Test
    void wideCharactersKeepLinesAligned() {
        for (int width : new int[] { 40, 60, 92, 120 }) {
            String out = strip(wide().renderBox(width, true));
            String[] lines = out.split("\n");
            int first = DisplayWidth.of(lines[0]);
            for (String line : lines) {
                assertEquals(first, DisplayWidth.of(line), width + ": " + line + "\n" + out);
            }
            assertTrue(first <= width, width + ": table is " + first + " wide\n" + out);
            String flat = out.replaceAll("[│ ]", "").replace("\n", "");
            assertTrue(flat.contains("日".repeat(50).substring(0, 10)), width + ": text lost\n" + out);
            assertTrue(flat.contains("👨‍👩‍👧"), width + ": emoji sequence split\n" + out);
        }
    }

    @Test
    void wideWordsSplitBetweenCharacters() {
        assertEquals(List.of("日本語の", "タイトル"), Table.wrap("日本語のタイトル", 8));
        assertEquals(List.of("日本語", "のタイ", "トル"), Table.wrap("日本語のタイトル", 7));
        assertEquals(List.of("e\u0301e\u0301", "e\u0301"), Table.wrap("e\u0301e\u0301e\u0301", 2));
    }

    /** Spec 006 US2: tones change nothing while colour is off. */
    @Test
    void tonesAreIgnoredWithoutColour() {
        Table toned = new Table(List.of("PR", "CI"))
                .add(List.of(Cell.of("a/b#1", Tone.BAD), Cell.status("2 failing", Tone.BAD)))
                .add(List.of(Cell.of("a/b#2"), Cell.lines(List.of("x", "y"), java.util.Arrays.asList(null, null),
                        List.of(Tone.GOOD, Tone.MUTED))));
        Table plain = new Table(List.of("PR", "CI"))
                .add(List.of(Cell.of("a/b#1"), Cell.of("2 failing")))
                .add(List.of(Cell.of("a/b#2"), Cell.of("x\ny")));
        for (int width : new int[] { 10, 40, 80 }) {
            assertEquals(plain.renderBox(width, false), toned.renderBox(width, false, false));
            assertEquals(toned.renderBox(width, false), toned.renderBox(width, false, false));
        }
    }

    private static String stripSgr(String s) {
        return s.replaceAll("\u001b\\[[0-9;]*m", "");
    }

    private static Table toned() {
        return new Table(List.of("PR", "Title", "CI"))
                .add(List.of(new Cell("a/b#1", "https://x/1", List.of(), Tone.GOOD, List.of(), false),
                        Cell.of(LONG_TITLE, Tone.BAD), Cell.of("passing", Tone.GOOD)))
                .add(List.of(Cell.of("a/b#2"), Cell.of("short", Tone.MUTED),
                        Cell.lines(List.of("1 failing", "1 pending"), java.util.Arrays.asList(null, null),
                                List.of(Tone.BAD, Tone.WARN))));
    }

    /** Spec 006 US1, FR-006: every wrapped line is styled on its own, and borders never are. */
    @Test
    void stylesWrapEachLineAndStopBeforeTheBorder() {
        String out = toned().renderBox(50, true, true);
        int styledTitleLines = 0;
        for (String line : out.split("\n")) {
            if (line.contains(Tone.BAD.style())) {
                styledTitleLines++;
                int reset = line.lastIndexOf(Tone.RESET);
                assertTrue(reset > 0 && reset < line.lastIndexOf('│'), line);
            }
            assertFalse(line.startsWith("\u001b"), "border styled: " + line);
        }
        assertTrue(styledTitleLines >= 3, "the long title wraps over several styled lines\n" + out);
        assertTrue(out.contains(Tone.HEADING.style() + "Title" + Tone.RESET), out);
        assertTrue(out.contains(Tone.GOOD.style() + Table.OSC8_START + "https://x/1"), "style outside the link\n" + out);
        assertTrue(out.contains(Tone.WARN.style() + "1 pending" + Tone.RESET), out);
    }

    /** Spec 006 SC-004 (no status cells here): with the style codes removed, coloured equals plain. */
    @Test
    void strippedColourEqualsPlain() {
        for (int width : new int[] { 40, 60, 80, 200 }) {
            assertEquals(strip(toned().renderBox(width, true, false)), strip(stripSgr(toned().renderBox(width, true, true))),
                    "width " + width);
        }
    }

    private static Table statuses(boolean symbolsAsText) {
        java.util.function.BiFunction<String, Tone, Cell> cell = (text, tone) -> symbolsAsText
                ? Cell.of(tone.symbol() == null ? text : tone.symbol() + " " + text)
                : Cell.status(text, tone);
        return new Table(List.of("PR", "Review", "Title"))
                .add(List.of(Cell.of("a/b#1"), cell.apply("approved", Tone.GOOD), Cell.of(LONG_TITLE)))
                .add(List.of(Cell.of("a/b#2"), cell.apply("review required", Tone.WARN), Cell.of("short")))
                .add(List.of(Cell.of("a/b#3"), cell.apply("—", Tone.MUTED), Cell.of("日本語")));
    }

    /** Spec 006 US3: symbols only with colour, counted in the width; SC-004 with symbols. */
    @Test
    void statusSymbolsOnlyWithColour() {
        String plain = statuses(false).renderBox(200, false, false);
        String coloured = stripSgr(statuses(false).renderBox(200, false, true));
        assertTrue(plain.contains("│ approved "), plain);
        assertFalse(plain.contains("✓"), plain);
        assertTrue(coloured.contains("│ ✓ approved "), coloured);
        assertTrue(coloured.contains("│ ● review required │"), coloured);
        assertTrue(coloured.contains("│ —      "), "muted cells get no symbol\n" + coloured);
        assertEquals(DisplayWidth.of(plain.split("\n")[0]) + 2, DisplayWidth.of(coloured.split("\n")[0]),
                "the status column widens by the symbol and its space");
        for (int width : new int[] { 40, 60, 92, 120 }) {
            String out = stripSgr(statuses(false).renderBox(width, false, true));
            int first = DisplayWidth.of(out.split("\n")[0]);
            for (String line : out.split("\n")) {
                assertEquals(first, DisplayWidth.of(line), width + ": " + line + "\n" + out);
            }
            assertEquals(statuses(true).renderBox(width, false, false), out, "SC-004 at " + width);
        }
    }

    @Test
    void symbolsGoOnEachNonEmptyLine() {
        Cell c = Cell.lines(List.of("", "Needs owner", "Closed (not planned)"), java.util.Arrays.asList(null, null, null),
                List.of(Tone.DEFAULT, Tone.BAD, Tone.MUTED)).asStatus();
        assertEquals("\n✗ Needs owner\nClosed (not planned)", Table.withSymbol(c).text());
        assertEquals("x", Table.withSymbol(Cell.of("x", Tone.GOOD)).text(), "not a status cell");
    }
}
