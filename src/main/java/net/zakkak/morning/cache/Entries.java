package net.zakkak.morning.cache;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * The cached records (data-model.md, "Cache").
 *
 * <p>Registered for reflection with everything reachable from it, because JSON reading or
 * writing starts here; a new type outside this graph needs the same annotation (ADR-0011).
 */
@RegisterForReflection(registerFullHierarchy = true)
public final class Entries {

    private Entries() {
    }

    /** A failed job's log excerpt and signature; immutable once the job has completed. */
    public record ExcerptEntry(long jobId, String jobName, long runId, String excerpt, List<String> signatureLines,
            String signatureHash, Instant savedAt) {
    }

    /** The {@code key: value} pairs an inputs job logged. */
    public record InputsEntry(long jobId, Map<String, String> values, Instant savedAt) {
    }

    /** Where a signature was seen. */
    public record Sighting(String section, long runId, String jobName, LocalDate date) {
    }

    public record SignatureEntry(String hash, String excerpt, List<Sighting> seenIn, String matchedIssue) {
        public SignatureEntry {
            seenIn = seenIn == null ? List.of() : List.copyOf(seenIn);
        }
    }

    /** An LLM root-cause verdict, keyed by signature, prompt version and model (research R9). */
    public record VerdictEntry(String inputHash, String matchedIssue, String rootCause, String confidence, String model,
            long inputTokens, long outputTokens, Instant savedAt) {
    }

    /** An LLM review hint, keyed by prompt version, model, head commit and the whole input (003 research R7, R10). */
    public record HintEntry(String inputHash, String note, String confidence, String model, long inputTokens,
            long outputTokens, Instant savedAt) {
    }

    /**
     * An LLM relatedness verdict for one failure signature of one PR, keyed by prompt version, model,
     * PR, head commit and signature (001 research R16).
     */
    public record RelatednessEntry(String inputHash, String related, String confidence, String reason, String model,
            long inputTokens, long outputTokens, Instant savedAt) {
    }

    /** One ranked item of a cached summary. */
    public record RankedEntry(String id, String why) {
    }

    /** An LLM summary, keyed by prompt version, model and the whole input (004 research R5). */
    public record SummaryEntry(String inputHash, List<RankedEntry> items, String model, long inputTokens, long outputTokens,
            Instant savedAt) {
    }
}
