package net.zakkak.morning.prs;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import net.zakkak.morning.prs.Relatedness.Confidence;
import net.zakkak.morning.prs.Relatedness.Related;

/** Research R16: strings normalised in code. */
class RelatednessAnswersTest {

    @Test
    void related() {
        assertEquals(Related.RELATED, RelatednessAnswers.related("Related"));
        assertEquals(Related.NOT_RELATED, RelatednessAnswers.related("not related"));
        assertEquals(Related.NOT_RELATED, RelatednessAnswers.related("Not_Related"));
        assertEquals(Related.NOT_RELATED, RelatednessAnswers.related(" NOT-RELATED "));
        assertEquals(Related.UNSURE, RelatednessAnswers.related("unsure"));
        assertEquals(Related.UNSURE, RelatednessAnswers.related(""));
        assertEquals(Related.UNSURE, RelatednessAnswers.related("N/A"));
        assertEquals(Related.UNSURE, RelatednessAnswers.related(null));
        assertEquals(Related.UNSURE, RelatednessAnswers.related("probably"));
    }

    @Test
    void confidence() {
        assertEquals(Confidence.HIGH, RelatednessAnswers.confidence("high"));
        assertEquals(Confidence.MEDIUM, RelatednessAnswers.confidence("medium"));
        assertEquals(Confidence.LOW, RelatednessAnswers.confidence(""));
        assertEquals(Confidence.LOW, RelatednessAnswers.confidence("N/A"));
        assertEquals(Confidence.LOW, RelatednessAnswers.confidence(null));
    }

    @Test
    void reasonIsAtMostTwoSentencesOnOneLine() {
        assertEquals("One. Two.", RelatednessAnswers.reason("One.\nTwo. Three."));
        assertEquals("Only one", RelatednessAnswers.reason("  Only one "));
        assertEquals("", RelatednessAnswers.reason(null));
    }
}
