package net.zakkak.morning.render;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** Spec 006 US4: widths in terminal columns (research R5). */
class DisplayWidthTest {

    @Test
    void asciiCountsOnePerCharacter() {
        assertEquals(3, DisplayWidth.of("abc"));
        assertEquals(0, DisplayWidth.of(""));
    }

    @Test
    void eastAsianWideCountsTwo() {
        assertEquals(6, DisplayWidth.of("日本語"));
        assertEquals(4, DisplayWidth.of("한국"));
        assertEquals(2, DisplayWidth.of("Ａ"));
    }

    @Test
    void combiningMarksCountZero() {
        assertEquals(1, DisplayWidth.of("é"));
        assertEquals(1, DisplayWidth.of("é"));
        assertEquals(0, DisplayWidth.of("́"));
    }

    @Test
    void emojiCountTwo() {
        assertEquals(2, DisplayWidth.of("✅"));
        assertEquals(2, DisplayWidth.of("⚠️"));
        assertEquals(2, DisplayWidth.of("👍🏽"));
        assertEquals(2, DisplayWidth.of("👨‍👩‍👧"));
        assertEquals(2, DisplayWidth.of("🇬🇷"));
        assertEquals(2, DisplayWidth.of("🐛"));
    }

    @Test
    void textSymbolsCountOne() {
        assertEquals(1, DisplayWidth.of("⚠"));
        assertEquals(5, DisplayWidth.of("✓ ✗ ●"));
        assertEquals(4, DisplayWidth.of("—−─│"));
    }

    @Test
    void controlCharactersCountZero() {
        assertEquals(0, DisplayWidth.of("\u001b"));
        assertEquals(1, DisplayWidth.of("a​"));
    }

    @Test
    void fitStopsAtClusterBoundaries() {
        assertEquals(2, DisplayWidth.fit("abc", 2));
        assertEquals(1, DisplayWidth.fit("日本語", 3));
        assertEquals(2, DisplayWidth.fit("日本語", 4));
        assertEquals(1, DisplayWidth.fit("日", 1), "at least one cluster");
        assertEquals("é".length(), DisplayWidth.fit("éx", 1));
        assertEquals("👨‍👩‍👧".length(), DisplayWidth.fit("👨‍👩‍👧a", 2));
    }
}
