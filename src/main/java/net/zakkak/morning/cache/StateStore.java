package net.zakkak.morning.cache;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import com.fasterxml.jackson.core.type.TypeReference;

/** {@code state.json}: per section, when it last finished without a GitHub error (research R8). */
public final class StateStore {

    private final Path file;

    public StateStore(Path cacheRoot) {
        this.file = cacheRoot.resolve("state.json");
    }

    public Optional<Instant> lastSuccess(String section) {
        return Optional.ofNullable(read().get(section));
    }

    public synchronized void markSuccess(String section, Instant at) {
        Map<String, Instant> state = read();
        state.put(section, at);
        CacheStore.write(file, state);
    }

    private Map<String, Instant> read() {
        if (!Files.isRegularFile(file)) {
            return new TreeMap<>();
        }
        try {
            return new TreeMap<>(CacheStore.JSON.readValue(file.toFile(), new TypeReference<Map<String, Instant>>() {
            }));
        } catch (IOException e) {
            return new TreeMap<>();
        }
    }
}
