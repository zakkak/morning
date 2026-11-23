package net.zakkak.morning.ci;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import net.zakkak.morning.ci.ReferenceExtractor.Comment;

class ReferenceExtractorTest {

    private static final IssueRef TRACKING = new IssueRef("graalvm/mandrel", 898);
    private static final Set<IssueRef> ALL_TRACKING = Set.of(TRACKING, new IssueRef("Karm/mandrel-integration-tests", 366));

    private static List<String> refs(List<Comment> comments, Instant reopened) {
        return ReferenceExtractor.extract(comments, comments.size(), reopened, TRACKING, ALL_TRACKING).refs().stream()
                .map(IssueRef::toString).toList();
    }

    private static Comment c(String at, String body) {
        return new Comment(Instant.parse(at), body);
    }

    @Test
    void formsOfReference() {
        assertEquals(List.of("quarkusio/quarkus#1", "quarkusio/quarkus#2", "oracle/graal#3", "graalvm/mandrel#4"),
                refs(List.of(c("2026-11-15T00:00:00Z", "https://github.com/quarkusio/quarkus/issues/1, "
                        + "https://github.com/quarkusio/quarkus/pull/2 oracle/graal#3 and #4.")), null));
    }

    @Test
    void ignored() {
        assertEquals(List.of(), refs(List.of(c("2026-11-15T00:00:00Z",
                "https://github.com/graalvm/mandrel/issues/345#issuecomment-99 "
                        + "Karm/mandrel-integration-tests#366 #898 "
                        + "```\noracle/graal#1\n``` <details><summary>Logs</summary> https://github.com/oracle/graal/issues/2 </details> "
                        + "a&#123; x/y#z")), null));
    }

    @Test
    void onlyTheCurrentStreak() {
        List<Comment> comments = List.of(c("2026-11-10T00:00:00Z", "#1"), c("2026-11-14T03:00:00Z", "#2"));
        assertEquals(List.of("graalvm/mandrel#2"), refs(comments, Instant.parse("2026-11-14T02:00:00Z")));
        assertEquals(List.of("graalvm/mandrel#1", "graalvm/mandrel#2"), refs(comments, null), "never reopened: all");
    }

    @Test
    void duplicatesOnce() {
        assertEquals(List.of("graalvm/mandrel#5"), refs(List.of(c("2026-11-15T00:00:00Z", "#5"),
                c("2026-11-15T01:00:00Z", "https://github.com/graalvm/mandrel/issues/5 and GraalVM/Mandrel#5")), null));
    }

    @Test
    void warnsWhenTheStreakMayStartBeforeTheFetchedComments() {
        List<Comment> fetched = List.of(c("2026-11-15T00:00:00Z", "#5"));
        assertTrue(ReferenceExtractor.extract(fetched, 40, Instant.parse("2026-11-14T00:00:00Z"), TRACKING, ALL_TRACKING)
                .warning().contains("older comments not read"));
        assertTrue(ReferenceExtractor.extract(fetched, 40, null, TRACKING, ALL_TRACKING).warning() != null, "never reopened");
        assertNull(ReferenceExtractor.extract(List.of(c("2026-11-13T00:00:00Z", "x"), c("2026-11-15T00:00:00Z", "#5")), 40,
                Instant.parse("2026-11-14T00:00:00Z"), TRACKING, ALL_TRACKING).warning(), "reopen is inside the fetched comments");
        assertNull(ReferenceExtractor.extract(fetched, 1, null, TRACKING, ALL_TRACKING).warning(), "all comments fetched");
    }
}
