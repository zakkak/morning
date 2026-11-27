package net.zakkak.morning.cache;

import java.time.Instant;

import com.fasterxml.jackson.databind.JsonNode;
import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * The latest result of one section (004 research R2): its {@code --format json} document, and the
 * last failure since then.
 *
 * <p>Registered for reflection with everything reachable from it, because JSON reading or
 * writing starts here; a new type outside this graph needs the same annotation (ADR-0011).
 *
 * @param savedAt when {@code document} was saved; null if the section never succeeded
 * @param document null if the section never succeeded
 * @param lastError null if the latest run succeeded
 */
@RegisterForReflection(registerFullHierarchy = true)
public record SavedResult(String section, String type, Instant savedAt, JsonNode document, LastError lastError) {

    public SavedResult {
        // Jackson reads a JSON null back as a NullNode
        document = document == null || document.isNull() || document.isMissingNode() ? null : document;
    }
}
