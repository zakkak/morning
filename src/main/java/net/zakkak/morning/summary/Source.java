package net.zakkak.morning.summary;

import java.time.Instant;

import net.zakkak.morning.cache.LastError;

/**
 * Where the summary's items come from: one configured section and its latest saved result.
 *
 * @param savedAt null when the section has no saved result
 */
public record Source(String section, String type, Instant savedAt, LastError lastError) {
}
