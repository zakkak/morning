package net.zakkak.morning.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import net.zakkak.morning.cache.CacheStore.Kind;
import net.zakkak.morning.cache.Entries.ExcerptEntry;
import net.zakkak.morning.cache.Entries.RelatednessEntry;
import net.zakkak.morning.cache.Entries.InputsEntry;

class CacheStoreTest {

    private static final Instant NOW = Instant.parse("2026-11-16T08:00:00Z");

    @TempDir
    Path dir;

    @Test
    void roundTrip() {
        CacheStore cache = new CacheStore(dir, false);
        ExcerptEntry e = new ExcerptEntry(42, "a / b", 7, "excerpt", List.of("line"), "abc", NOW);
        cache.put(Kind.EXCERPTS, "42", e);
        assertEquals(Optional.of(e), cache.get(Kind.EXCERPTS, "42", ExcerptEntry.class));
        assertTrue(Files.isRegularFile(dir.resolve("excerpts/42.json")));
        assertEquals(Optional.empty(), cache.get(Kind.INPUTS, "42", InputsEntry.class));
        RelatednessEntry r = new RelatednessEntry("k", "NOT_RELATED", "HIGH", "reason", "m", 10, 2, NOW);
        cache.put(Kind.PR_RELATEDNESS, "k", r);
        assertEquals(Optional.of(r), cache.get(Kind.PR_RELATEDNESS, "k", RelatednessEntry.class));
        assertTrue(Files.isRegularFile(dir.resolve("llm/pr-relatedness/k.json")));
    }

    @Test
    void noTemporaryFilesAreLeftBehind() throws IOException {
        new CacheStore(dir, false).put(Kind.INPUTS, "1", new InputsEntry(1, Map.of("issue-number", "898"), NOW));
        try (Stream<Path> files = Files.list(dir.resolve("inputs"))) {
            assertEquals(List.of("1.json"), files.map(p -> p.getFileName().toString()).toList());
        }
    }

    @Test
    void corruptEntryIsAMiss() throws IOException {
        Files.createDirectories(dir.resolve("inputs"));
        Files.writeString(dir.resolve("inputs/1.json"), "{not json");
        assertEquals(Optional.empty(), new CacheStore(dir, false).get(Kind.INPUTS, "1", InputsEntry.class));
    }

    @Test
    void refreshMissesButStillWrites() {
        CacheStore refreshing = new CacheStore(dir, true);
        refreshing.put(Kind.INPUTS, "1", new InputsEntry(1, Map.of(), NOW));
        assertEquals(Optional.empty(), refreshing.get(Kind.INPUTS, "1", InputsEntry.class));
        assertTrue(new CacheStore(dir, false).get(Kind.INPUTS, "1", InputsEntry.class).isPresent());
    }

    @Test
    void pruneDeletesOldEntriesOnly() throws IOException {
        CacheStore cache = new CacheStore(dir, false);
        cache.put(Kind.INPUTS, "old", new InputsEntry(1, Map.of(), NOW));
        cache.put(Kind.INPUTS, "new", new InputsEntry(2, Map.of(), NOW));
        new StateStore(dir).markSuccess("s", NOW);
        Files.setLastModifiedTime(dir.resolve("inputs/old.json"), FileTime.from(NOW.minusSeconds(31L * 86400)));
        Files.setLastModifiedTime(dir.resolve("state.json"), FileTime.from(NOW.minusSeconds(90L * 86400)));
        cache.prune(Clock.fixed(NOW, ZoneOffset.UTC));
        assertFalse(Files.exists(dir.resolve("inputs/old.json")));
        assertTrue(Files.exists(dir.resolve("inputs/new.json")));
        assertTrue(Files.exists(dir.resolve("state.json")));
    }

    @Test
    void keysCannotEscapeTheCache() {
        assertThrows(IllegalArgumentException.class, () -> new CacheStore(dir, false).put(Kind.INPUTS, "../x", "v"));
    }

    @Test
    void stateSurvivesRefresh() {
        StateStore state = new StateStore(dir);
        assertEquals(Optional.empty(), state.lastSuccess("Mandrel CI"));
        state.markSuccess("Mandrel CI", NOW);
        state.markSuccess("Other", NOW.plusSeconds(1));
        new CacheStore(dir, true).prune(Clock.fixed(NOW, ZoneOffset.UTC));
        assertEquals(Optional.of(NOW), new StateStore(dir).lastSuccess("Mandrel CI"));
    }

    @Test
    void defaultRoot() {
        assertEquals(Path.of("/c"), CacheStore.defaultRoot(Optional.of("/c"), k -> "/x"));
        assertEquals(Path.of("/x/morning"), CacheStore.defaultRoot(Optional.empty(), Map.of("XDG_CACHE_HOME", "/x")::get));
        assertEquals(Path.of(System.getProperty("user.home"), ".cache/morning"),
                CacheStore.defaultRoot(Optional.empty(), k -> null));
    }
}
