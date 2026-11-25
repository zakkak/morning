package net.zakkak.morning.cache;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.stream.Stream;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * {@code results/{key}.json}: the latest result of each section, saved by every command and read by
 * {@code summary} (004 research R2). Not part of {@link CacheStore}: {@code --refresh} must not hide
 * these.
 */
public final class ResultStore {

    private final Path dir;

    public ResultStore(Path cacheRoot) {
        this.dir = cacheRoot.resolve("results");
    }

    /** The section's latest document, replacing the previous one and clearing any failure. */
    public void save(String section, String type, JsonNode document, Instant at) {
        CacheStore.write(file(section), new SavedResult(section, type, at, document, null));
    }

    /** Records a failure, keeping the last good document (spec 004 scenario 2). */
    public void fail(String section, String type, String message, Instant at) {
        Optional<SavedResult> previous = load(section);
        CacheStore.write(file(section), new SavedResult(section, type, previous.map(SavedResult::savedAt).orElse(null),
                previous.map(SavedResult::document).orElse(null), new LastError(at, message)));
    }

    public Optional<SavedResult> load(String section) {
        Path f = file(section);
        if (!Files.isRegularFile(f)) {
            return Optional.empty();
        }
        try {
            return Optional.of(CacheStore.JSON.readValue(f.toFile(), SavedResult.class));
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    /** Deletes results not written for 30 days. */
    public void prune(Clock clock) {
        if (!Files.isDirectory(dir)) {
            return;
        }
        FileTime cutoff = FileTime.from(clock.instant().minus(CacheStore.MAX_AGE));
        try (Stream<Path> files = Files.list(dir)) {
            files.filter(f -> f.toString().endsWith(".json")).forEach(f -> {
                try {
                    if (Files.getLastModifiedTime(f).compareTo(cutoff) < 0) {
                        Files.deleteIfExists(f);
                    }
                } catch (IOException e) {
                    // best effort
                }
            });
        } catch (IOException e) {
            // best effort
        }
    }

    Path file(String section) {
        return dir.resolve(key(section) + ".json");
    }

    /** The first 32 hex characters of the SHA-256 of the section name: safe for any name, and stable. */
    static String key(String section) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(section.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(h).substring(0, 32);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
