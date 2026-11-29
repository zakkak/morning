package net.zakkak.morning.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.Test;

class TerminalInfoTest {
    @Test
    void widthPrecedence() {
        assertEquals(70, TerminalInfo.width(70, Map.of("COLUMNS", "90")::get, () -> 100));
        assertEquals(90, TerminalInfo.width(null, Map.of("COLUMNS", "90")::get, () -> 100));
        assertEquals(100, TerminalInfo.width(null, Map.of("COLUMNS", "x")::get, () -> 100));
        assertEquals(120, TerminalInfo.width(null, k -> null, () -> null));
    }

    /** Spec 006 FR-004: colour only on a terminal, without NO_COLOR, and not on a dumb terminal. */
    @Test
    void colourDecision() {
        assertTrue(TerminalInfo.colour(true, k -> null));
        assertFalse(TerminalInfo.colour(false, k -> null));
        assertFalse(TerminalInfo.colour(true, Map.of("NO_COLOR", "1")::get));
        assertTrue(TerminalInfo.colour(true, Map.of("NO_COLOR", "")::get), "empty NO_COLOR is unset");
        assertFalse(TerminalInfo.colour(true, Map.of("TERM", "dumb")::get));
        assertTrue(TerminalInfo.colour(true, Map.of("TERM", "xterm-256color")::get));
    }
}
