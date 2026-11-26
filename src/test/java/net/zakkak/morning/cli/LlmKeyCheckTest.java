package net.zakkak.morning.cli;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import net.zakkak.morning.config.CiStatusSection;
import net.zakkak.morning.config.MyPrsSection;
import net.zakkak.morning.config.ReviewCandidatesSection;
import net.zakkak.morning.config.SummarySection;
import net.zakkak.morning.config.Section;

class LlmKeyCheckTest {

    private static final List<Section> CI = List.of(new CiStatusSection(null, "a/b", null, null, null, null, null, null));
    private static final List<Section> PRS = List.of(new MyPrsSection(null, null, null));
    private static final List<Section> REVIEWS = List.of(new ReviewCandidatesSection(null, "a/b", List.of("x"), null, null,
            null, null, null, null));

    private static LlmKeyCheck check(boolean present, List<String> asked) {
        LlmKeyCheck c = new LlmKeyCheck();
        c.keyEnv = LlmKeyCheck.KEY_ENV;
        c.present = name -> {
            asked.add(name);
            return present;
        };
        return c;
    }

    @Test
    void missingKeyIsAUsageErrorWhenNeeded() {
        MorningException e = assertThrows(MorningException.class, () -> check(false, new ArrayList<>()).check(CI, false, true, 15));
        assertEquals(ExitCodes.USAGE, e.exitCode());
        assertEquals("LLM API key not found. Set QUARKUS_LANGCHAIN4J_ANTHROPIC_API_KEY, or pass --no-llm.", e.getMessage());
    }

    /** 001 research R18: the relatedness verdicts need the key. */
    @Test
    void prsNeedsTheKey() {
        assertThrows(MorningException.class, () -> check(false, new ArrayList<>()).check(PRS, false, true, 15));
        assertDoesNotThrow(() -> check(false, new ArrayList<>()).check(PRS, false, false, 15), "llm.enabled: false");
        assertDoesNotThrow(() -> check(false, new ArrayList<>()).check(PRS, false, true, 0), "--max-llm-calls=0");
    }

    @Test
    void notNeededMeansNotChecked() {
        List<String> asked = new ArrayList<>();
        LlmKeyCheck c = check(false, asked);
        assertDoesNotThrow(() -> c.check(CI, true, true, 15), "--no-llm");
        assertDoesNotThrow(() -> c.check(CI, false, false, 15), "llm.enabled: false");
        assertDoesNotThrow(() -> c.check(CI, false, true, 0), "--max-llm-calls=0");
        assertDoesNotThrow(() -> c.check(PRS, true, true, 15), "prs --no-llm");
        assertDoesNotThrow(() -> c.check(REVIEWS, false, true, 15, false), "reviews without --explain");
        assertDoesNotThrow(() -> c.check(REVIEWS, true, true, 15, true), "reviews --explain --no-llm");
        assertEquals(List.of(), asked);
    }

    @Test
    void aSummaryNeedsTheKey() {
        List<Section> summary = List.of(new SummarySection(null, null));
        assertThrows(MorningException.class, () -> check(false, new ArrayList<>()).check(summary, false, true, 15));
        assertDoesNotThrow(() -> check(false, new ArrayList<>()).check(summary, true, true, 15), "--no-llm");
    }

    @Test
    void explainNeedsTheKey() {
        assertThrows(MorningException.class, () -> check(false, new ArrayList<>()).check(REVIEWS, false, true, 15, true));
    }

    @Test
    void presentKeyPasses() {
        List<String> asked = new ArrayList<>();
        assertDoesNotThrow(() -> check(true, asked).check(CI, false, true, 15));
        assertEquals(List.of("QUARKUS_LANGCHAIN4J_ANTHROPIC_API_KEY"), asked);
    }
}
