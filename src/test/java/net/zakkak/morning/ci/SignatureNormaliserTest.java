package net.zakkak.morning.ci;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

import org.junit.jupiter.api.Test;

class SignatureNormaliserTest {

    private static SignatureNormaliser.Signature ofLog(String fixture) throws IOException {
        return SignatureNormaliser.of(LogExcerpter.excerpt(Files.readString(CiFixtures.DIR.resolve(fixture))).matchedLines());
    }

    @Test
    void sameFailureOnAnotherDayRunOrBranchHasTheSameHash() throws IOException {
        // Q IT Main: different days, pids, ports, temp dirs
        String a = ofLog("rest/logs/10012.txt").hash();
        assertEquals(a, ofLog("rest/logs/10002.txt").hash());
        assertEquals(a, ofLog("rest/logs/10018.txt").hash());
        assertEquals(a, ofLog("rest/logs/10041.txt").hash());
    }

    @Test
    void differentFailingTestHasADifferentHash() throws IOException {
        // same shape, durations differ by day; BarResourceTest vs FooResourceTest
        assertNotEquals(ofLog("rest/logs/10013.txt").hash(), ofLog("rest/logs/10003.txt").hash());
    }

    @Test
    void exitCodeLineAloneStillGivesASignature() {
        SignatureNormaliser.Signature s = SignatureNormaliser.of(List.of("2026-11-16T01:00:00.1234567Z ##[error]Process completed with exit code 1."));
        assertEquals(List.of("##[error]Process completed with exit code 1."), s.lines());
        assertEquals(64, s.hash().length());
    }

    @Test
    void exitCodeLineIsDroppedWhenOtherLinesRemain() throws IOException {
        assertFalse(ofLog("rest/logs/10012.txt").lines().stream().anyMatch(l -> l.startsWith("##[error]Process completed")));
    }

    @Test
    void volatileParts() {
        assertEquals("[ERROR] Tests run: 3, Failures: 1, Time elapsed: <t> <<< FAILURE! - in a.B",
                SignatureNormaliser.normalise("2026-11-16T02:01:00.0000001Z \u001B[1;31m[ERROR]\u001B[m Tests run: 3, Failures: 1, Time elapsed: 12.345 s <<< FAILURE! - in a.B"));
        assertEquals("[ERROR] testsuite .... FAILURE [<t>]", SignatureNormaliser.normalise("[ERROR] testsuite .... FAILURE [36:38 min]"));
        assertEquals("See .../build-and-run.log", SignatureNormaliser.normalise("See /home/runner/work/mandrel/target/build-and-run.log"));
        assertEquals("port localhost:<port> commit <hex> pid <n> id <uuid>",
                SignatureNormaliser.normalise("port localhost:40123 commit 1a2b3c4d5e pid 3508 id cbebf5b4-5415-4e77-ada6-76f2e50401c2"));
        assertEquals("at Foo.bar(Foo.java:213)", SignatureNormaliser.normalise("at Foo.bar(Foo.java:213)"));
    }

    @Test
    void savedLiveExcerptsAreStable() throws IOException {
        for (String f : List.of("excerpts/nightly-mandrel-it.txt", "excerpts/biweekly-qit-main.txt", "excerpts/weekly-mandrel-it.txt")) {
            String log = Files.readString(CiFixtures.DIR.resolve(f));
            SignatureNormaliser.Signature once = SignatureNormaliser.of(LogExcerpter.excerpt(log).matchedLines());
            // the same log a day later, with shifted timestamps
            SignatureNormaliser.Signature later = SignatureNormaliser.of(LogExcerpter.excerpt(log.replace("2026-11-1", "2026-11-2")).matchedLines());
            assertEquals(once.hash(), later.hash(), f);
            assertFalse(once.lines().isEmpty(), f);
            assertTrue(once.lines().stream().noneMatch(l -> l.matches(".*20\\d\\d-\\d\\d-\\d\\d.*")), f + ": " + once.lines());
        }
    }
}
