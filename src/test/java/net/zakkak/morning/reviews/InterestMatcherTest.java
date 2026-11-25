package net.zakkak.morning.reviews;

import static net.zakkak.morning.reviews.ReviewFixtures.ME;
import static net.zakkak.morning.reviews.ReviewFixtures.NOW;
import static net.zakkak.morning.reviews.ReviewFixtures.pr;
import static net.zakkak.morning.reviews.ReviewFixtures.section;
import static net.zakkak.morning.reviews.ReviewFixtures.with;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

/** Research R4. */
class InterestMatcherTest {

    private final InterestMatcher matcher = new InterestMatcher(section(List.of("area/native-image", "area/mandrel"),
            List.of("**/graal/**", "**/*Substitution*.java"), List.of("mandrel", "native")));

    @Test
    void labelIsCaseInsensitive() {
        Match m = matcher.match(pr(1, "Fix", List.of("Area/Native-Image"), List.of("a.java")), ME).orElseThrow();
        assertEquals(List.of(new Reason(Reason.Kind.LABEL, "area/native-image")), m.reasons());
    }

    @Test
    void pathGivesTheFirstGlobAndEveryMatchingFile() {
        Match m = matcher.match(pr(2, "Fix", List.of(),
                List.of("x/FooSubstitutions.java", "a/graal/B.java", "README.md")), ME).orElseThrow();
        assertEquals(List.of(new Reason(Reason.Kind.PATH, "**/graal/**")), m.reasons());
        assertEquals(List.of("a/graal/B.java", "x/FooSubstitutions.java"), m.matchingPaths());
        assertFalse(m.tooBig());
    }

    @Test
    void keywordIsACaseInsensitiveSubstring() {
        Match m = matcher.match(pr(3, "Bump MANDREL to 25.0.1", List.of(), List.of("pom.xml")), ME).orElseThrow();
        assertEquals(List.of(new Reason(Reason.Kind.KEYWORD, "mandrel")), m.reasons());
    }

    @Test
    void reviewRequestComesFirst() {
        ScannedPr p = with(pr(4, "Native fix", List.of("area/mandrel"), List.of("a/graal/B.java")), 1, List.of("ZAKKAK"), NOW, 1);
        assertEquals(List.of(Reason.REVIEW_REQUESTED, new Reason(Reason.Kind.LABEL, "area/mandrel"),
                new Reason(Reason.Kind.PATH, "**/graal/**"), new Reason(Reason.Kind.KEYWORD, "native")),
                matcher.match(p, ME).orElseThrow().reasons());
    }

    @Test
    void reviewRequestAloneIsEnough() {
        ScannedPr p = with(pr(5, "Docs", List.of(), List.of("docs/a.adoc")), 1, List.of(ME), NOW, 1);
        assertEquals(List.of(Reason.REVIEW_REQUESTED), matcher.match(p, ME).orElseThrow().reasons());
    }

    @Test
    void irrelevantIsEmpty() {
        assertTrue(matcher.match(pr(6, "Docs", List.of("area/docs"), List.of("docs/a.adoc")), ME).isEmpty());
        ScannedPr otherReviewer = with(pr(7, "Docs", List.of(), List.of("docs/a.adoc")), 1, List.of("someone"), NOW, 1);
        assertTrue(matcher.match(otherReviewer, ME).isEmpty());
    }

    @Test
    void tooBigSkipsPaths() {
        ScannedPr big = with(pr(8, "Refactor", List.of(), List.of("a/graal/B.java")), 101, List.of(), NOW, 1);
        assertTrue(matcher.match(big, ME).isEmpty());
        ScannedPr labelled = with(pr(9, "Refactor", List.of("area/native-image"), List.of("a/graal/B.java")), 101,
                List.of(), NOW, 1);
        Match m = matcher.match(labelled, ME).orElseThrow();
        assertEquals(List.of(new Reason(Reason.Kind.LABEL, "area/native-image")), m.reasons());
        assertTrue(m.tooBig());
        assertEquals(List.of(), m.matchingPaths());
        ScannedPr hundred = with(pr(10, "Refactor", List.of(), List.of("a/graal/B.java")), 100, List.of(), NOW, 1);
        assertFalse(matcher.match(hundred, ME).orElseThrow().tooBig());
    }
}
