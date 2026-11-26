package net.zakkak.morning.llm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

/**
 * 001 contracts/llm.md: refusals and budgets happen before any gateway call. The gateway is null,
 * so a call that reached it fails with "error: …": the refusals below also prove nothing was fetched.
 */
class PrToolsTest {

    private static PrToolScope scope(AtomicInteger run) {
        return new PrToolScope("graalvm/mandrel", 7, Set.of("a/B.java"), run);
    }

    @Test
    void pathOutsideThePrIsRefused() {
        PrTools tools = new PrTools(null, scope(new AtomicInteger(10)));
        assertEquals("refused: ../etc/passwd is not one of the pull request's changed files", tools.getPrDiff("../etc/passwd"));
        assertEquals("refused: null is not one of the pull request's changed files", tools.getPrDiff(null));
    }

    @Test
    void oneCallPerAnalysis() {
        AtomicInteger run = new AtomicInteger(10);
        PrTools tools = new PrTools(null, scope(run));
        assertEquals("error: nullpointerexception", tools.getPrDiff("a/B.java"), "the first call reaches the gateway");
        assertEquals(PrTools.EXHAUSTED, tools.getPrDiff("a/B.java"));
        assertEquals(9, run.get());
    }

    @Test
    void runWideBudgetIsShared() {
        AtomicInteger run = new AtomicInteger(1);
        PrToolScope a = scope(run);
        PrToolScope b = scope(run);
        assertTrue(a.take());
        assertFalse(b.take());
        assertEquals(PrTools.EXHAUSTED, new PrTools(null, scope(run)).getPrDiff("a/B.java"));
    }
}
