package net.zakkak.morning.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.JsonNode;

/** 004 research R2. */
class ResultStoreTest {

    private static final Instant T1 = Instant.parse("2026-11-24T08:00:00Z");
    private static final Instant T2 = Instant.parse("2026-11-25T08:00:00Z");

    @TempDir
    Path dir;

    private static JsonNode doc(String schema) throws Exception {
        return CacheStore.JSON.readTree("{\"schema\":\"" + schema + "\",\"rows\":[1,2]}");
    }

    @Test
    void saveThenLoad() throws Exception {
        ResultStore store = new ResultStore(dir);
        store.save("Mandrel CI", "ci-status", doc("morning.ci-status/1"), T1);
        SavedResult r = store.load("Mandrel CI").orElseThrow();
        assertEquals("ci-status", r.type());
        assertEquals(T1, r.savedAt());
        assertEquals("morning.ci-status/1", r.document().path("schema").asText());
        assertNull(r.lastError());
    }

    @Test
    void failureKeepsTheLastDocument() throws Exception {
        ResultStore store = new ResultStore(dir);
        store.save("Mandrel CI", "ci-status", doc("morning.ci-status/1"), T1);
        store.fail("Mandrel CI", "ci-status", "GitHub request ReviewScan failed: Code=403", T2);
        SavedResult r = store.load("Mandrel CI").orElseThrow();
        assertEquals(T1, r.savedAt());
        assertEquals("morning.ci-status/1", r.document().path("schema").asText());
        assertEquals(new LastError(T2, "GitHub request ReviewScan failed: Code=403"), r.lastError());
        store.save("Mandrel CI", "ci-status", doc("morning.ci-status/1"), T2);
        assertNull(store.load("Mandrel CI").orElseThrow().lastError(), "a success clears the failure");
    }

    @Test
    void failureWithoutAPreviousResult() {
        ResultStore store = new ResultStore(dir);
        store.fail("New", "my-prs", "boom", T2);
        SavedResult r = store.load("New").orElseThrow();
        assertNull(r.document());
        assertNull(r.savedAt());
        assertEquals("boom", r.lastError().message());
    }

    @Test
    void keysAreStableAndDistinct() {
        assertEquals(ResultStore.key("a b/c"), ResultStore.key("a b/c"));
        assertNotEquals(ResultStore.key("a b/c"), ResultStore.key("a b c"));
        assertTrue(ResultStore.key("Quarkus native-image reviews").matches("[0-9a-f]{32}"));
    }

    @Test
    void corruptFileIsNoResult() throws Exception {
        ResultStore store = new ResultStore(dir);
        Files.createDirectories(store.file("x").getParent());
        Files.writeString(store.file("x"), "{not json");
        assertTrue(store.load("x").isEmpty());
    }

    @Test
    void oldResultsArePruned() throws Exception {
        ResultStore store = new ResultStore(dir);
        store.save("old", "my-prs", doc("s"), T1);
        store.save("new", "my-prs", doc("s"), T1);
        Files.setLastModifiedTime(store.file("old"), FileTime.from(T2.minus(Duration.ofDays(31))));
        Files.setLastModifiedTime(store.file("new"), FileTime.from(T2.minus(Duration.ofDays(29))));
        store.prune(Clock.fixed(T2, ZoneOffset.UTC));
        assertTrue(store.load("old").isEmpty());
        assertTrue(store.load("new").isPresent());
    }
}
