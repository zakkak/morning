package net.zakkak.morning.cache;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

/**
 * The on-disk cache (research R8): plain JSON files under {@code <root>/<kind>/<key>.json},
 * written to a temporary file and moved into place, so a crash never leaves a partial entry.
 * With {@code refresh}, reads miss but writes still happen.
 */
public final class CacheStore {

    /** What is cached, and where. */
    public enum Kind {
        EXCERPTS("excerpts"),
        INPUTS("inputs"),
        SIGNATURES("signatures"),
        CI_ROOT_CAUSE("llm/ci-root-cause"),
        REVIEW_HINT("llm/review-hint"),
        SUMMARY("llm/summary"),
        PR_RELATEDNESS("llm/pr-relatedness");

        final String dir;

        Kind(String dir) {
            this.dir = dir;
        }
    }

    static final Duration MAX_AGE = Duration.ofDays(30);
    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9._-]{1,128}");

    static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(SerializationFeature.INDENT_OUTPUT);

    private final Path root;
    private final boolean refresh;

    public CacheStore(Path root, boolean refresh) {
        this.root = root;
        this.refresh = refresh;
    }

    /** {@code configured}, else {@code $XDG_CACHE_HOME/morning}, else {@code ~/.cache/morning}. */
    public static Path defaultRoot(Optional<String> configured, Function<String, String> env) {
        if (configured.isPresent() && !configured.get().isBlank()) {
            return Path.of(configured.get());
        }
        String xdg = env.apply("XDG_CACHE_HOME");
        Path base = xdg != null && !xdg.isBlank() ? Path.of(xdg) : Path.of(System.getProperty("user.home"), ".cache");
        return base.resolve("morning");
    }

    public Path root() {
        return root;
    }

    public <T> Optional<T> get(Kind kind, String key, Class<T> type) {
        if (refresh) {
            return Optional.empty();
        }
        Path file = file(kind, key);
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try {
            return Optional.of(JSON.readValue(file.toFile(), type));
        } catch (IOException e) {
            // A corrupt or outdated entry is a cache miss; it is overwritten on the next put.
            return Optional.empty();
        }
    }

    public void put(Kind kind, String key, Object value) {
        write(file(kind, key), value);
    }

    /** Deletes cache entries older than 30 days. {@code state.json} is kept. */
    public void prune(Clock clock) {
        FileTime cutoff = FileTime.from(clock.instant().minus(MAX_AGE));
        for (Kind kind : Kind.values()) {
            Path dir = root.resolve(kind.dir);
            if (!Files.isDirectory(dir)) {
                continue;
            }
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
    }

    private Path file(Kind kind, String key) {
        if (!KEY.matcher(key).matches()) {
            throw new IllegalArgumentException("invalid cache key: " + key);
        }
        return root.resolve(kind.dir).resolve(key + ".json");
    }

    static void write(Path file, Object value) {
        try {
            Files.createDirectories(file.getParent());
            Path tmp = Files.createTempFile(file.getParent(), ".tmp-", ".json");
            try {
                JSON.writeValue(tmp.toFile(), value);
                try {
                    Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("cannot write cache entry " + file, e);
        }
    }
}
