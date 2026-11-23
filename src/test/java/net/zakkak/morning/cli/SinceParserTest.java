package net.zakkak.morning.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

class SinceParserTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-16T08:00:00Z"), ZoneOffset.UTC);

    @Test
    void relative() {
        assertEquals(Instant.parse("2026-11-15T08:00:00Z"), SinceParser.parse("24h", CLOCK));
        assertEquals(Instant.parse("2026-11-13T08:00:00Z"), SinceParser.parse("3d", CLOCK));
    }

    @Test
    void instantAndDate() {
        assertEquals(Instant.parse("2026-11-15T07:30:00Z"), SinceParser.parse("2026-11-15T07:30:00Z", CLOCK));
        assertEquals(Instant.parse("2026-11-15T00:00:00Z"), SinceParser.parse("2026-11-15", CLOCK));
    }

    @Test
    void garbageIsAUsageError() {
        MorningException e = assertThrows(MorningException.class, () -> SinceParser.parse("yesterday", CLOCK));
        assertEquals(ExitCodes.USAGE, e.exitCode());
        assertTrue(e.getMessage().startsWith("--since: cannot parse \"yesterday\""), e.getMessage());
    }
}
