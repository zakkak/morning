package net.zakkak.morning.ci;

import java.util.List;

/**
 * A failed job's normalised signature (research R5).
 *
 * @param excerpt         the log excerpt, at most 32 KB
 * @param normalisedLines the lines that were hashed
 */
public record FailureSignature(String hash, String excerpt, List<String> normalisedLines) {
    public FailureSignature {
        normalisedLines = List.copyOf(normalisedLines);
    }
}
