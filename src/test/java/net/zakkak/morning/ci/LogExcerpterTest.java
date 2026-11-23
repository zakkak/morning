package net.zakkak.morning.ci;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

class LogExcerpterTest {

    @Test
    void keepsMarkersWithTenLinesOfContextAndNoDuplicates() {
        String log = IntStream.range(0, 30).mapToObj(i -> "2026-11-16T01:00:00.0000000Z line " + i).collect(Collectors.joining("\n"))
                + "\n2026-11-16T01:00:00.0000000Z [ERROR] Tests run: 1, Failures: 1"
                + "\n2026-11-16T01:00:00.0000000Z [ERROR] Failures: "
                + "\n2026-11-16T01:00:00.0000000Z trailing line\n";
        LogExcerpter.Excerpt e = LogExcerpter.excerpt(log);
        List<String> lines = e.text().lines().toList();
        assertEquals("line 20", lines.get(0));
        assertEquals(12, lines.size());
        assertEquals(List.of("[ERROR] Tests run: 1, Failures: 1", "[ERROR] Failures: "), e.matchedLines());
        assertFalse(e.text().contains("trailing"));
    }

    @Test
    void stripsAnsiAndTimestamps() {
        LogExcerpter.Excerpt e = LogExcerpter.excerpt("2026-11-16T01:00:00.1234567Z \u001B[1;31m[ERROR]\u001B[m Tests run: 2, Failures: 1\n");
        assertEquals("[ERROR] Tests run: 2, Failures: 1\n", e.text());
    }

    @Test
    void markers() {
        for (String m : List.of("Error: Image build request failed", "##[error]Process completed with exit code 1.",
                "[ERROR]   Foo.bar:42 expected", "[ERROR] Failures: ", "[ERROR] Tests run: 3", "[ERROR] testsuite ... FAILURE [1:00 min]",
                "[ERROR] a.B.c  Time elapsed: 1.2 s  <<< FAILURE!", "[ERROR] Caused by: java.io.IOException: x",
                "java.lang.IllegalStateException: boom", "org.opentest4j.AssertionFailedError: expected")) {
            assertTrue(LogExcerpter.isMarker(m), m);
        }
        for (String m : List.of("[INFO] Tests run: 3, Failures: 0", "[ERROR] ", "Running tests", "WARNING: Error: in text")) {
            assertFalse(LogExcerpter.isMarker(m), m);
        }
    }

    @Test
    void capsTheSizeShrinkingContextFirst() {
        StringBuilder log = new StringBuilder();
        for (int i = 0; i < 4000; i++) {
            log.append("context line ").append(i).append(" ").append("x".repeat(20)).append('\n');
            if (i % 5 == 4) {
                log.append("[ERROR] Tests run: ").append(i).append('\n');
            }
        }
        LogExcerpter.Excerpt e = LogExcerpter.excerpt(log.toString());
        assertTrue(e.text().length() <= LogExcerpter.MAX_BYTES, "length " + e.text().length());
        assertEquals(800, e.matchedLines().size());
    }

    @Test
    void truncatesWhenMarkersAloneAreTooBig() {
        String log = IntStream.range(0, 3000).mapToObj(i -> "[ERROR] Tests run: " + i + " " + "y".repeat(30)).collect(Collectors.joining("\n"));
        LogExcerpter.Excerpt e = LogExcerpter.excerpt(log);
        assertTrue(e.text().length() <= LogExcerpter.MAX_BYTES);
        assertTrue(e.text().endsWith(LogExcerpter.TRUNCATED + "\n"));
    }

    @Test
    void fixtureLog() throws IOException {
        LogExcerpter.Excerpt e = LogExcerpter.excerpt(Files.readString(CiFixtures.DIR.resolve("rest/logs/10013.txt")));
        assertTrue(e.text().contains("BarResourceTest.testBar:42"));
        assertFalse(e.text().contains("\u001B"));
    }
}
