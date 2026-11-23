package net.zakkak.morning.llm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

/**
 * Refusals and budgets happen before any gateway call. The gateway is null here, so a call that
 * reached it would fail: every assertion below also proves that nothing was fetched.
 */
class CiToolsTest {

    private static ToolScope scope(AtomicInteger run) {
        return new ToolScope(Set.of("graalvm/mandrel", "oracle/graal"), id -> id == 10012, run);
    }

    @Test
    void refusalsFetchNothing() {
        CiTools tools = new CiTools(null, scope(new AtomicInteger(10)));
        assertEquals("refused: job 999 was not fetched in this run", tools.moreLog(999, 1, 10));
        assertEquals("refused: repository evil/repo is not allowed", tools.getIssue("evil/repo", 1));
        assertEquals("refused: repository evil/repo is not allowed", tools.searchIssues("evil/repo", "x"));
        assertEquals("refused: repository evil/repo is not allowed", tools.getFile("evil/repo", "main", "pom.xml"));
        for (String q : new String[] { "repo:evil/repo x", "org:evil", "x user:me", "-repo:a/b" }) {
            assertTrue(tools.searchIssues("graalvm/mandrel", q).startsWith("refused: the query may not contain"), q);
        }
        assertEquals("refused: invalid path", tools.getFile("graalvm/mandrel", "main", "../../etc/passwd"));
    }

    @Test
    void reposAreMatchedCaseInsensitively() {
        ToolScope s = scope(new AtomicInteger(10));
        assertTrue(s.repoAllowed("GraalVM/Mandrel"));
        assertFalse(s.repoAllowed(null));
    }

    @Test
    void fivePerAnalysis() {
        ToolScope s = scope(new AtomicInteger(100));
        for (int i = 0; i < ToolScope.CALLS_PER_ANALYSIS; i++) {
            assertTrue(s.take());
        }
        CiTools tools = new CiTools(null, s);
        assertEquals(CiTools.EXHAUSTED, tools.moreLog(10012, 1, 10));
        assertEquals(CiTools.EXHAUSTED, tools.getIssue("oracle/graal", 1));
    }

    @Test
    void runWideBudgetIsShared() {
        AtomicInteger run = new AtomicInteger(3);
        ToolScope a = scope(run);
        ToolScope b = scope(run);
        assertTrue(a.take());
        assertTrue(a.take());
        assertTrue(b.take());
        assertEquals(CiTools.EXHAUSTED, new CiTools(null, b).getIssue("oracle/graal", 1));
        assertEquals(CiTools.EXHAUSTED, new CiTools(null, a).moreLog(10012, 1, 2));
    }
}
