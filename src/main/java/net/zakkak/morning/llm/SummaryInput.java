package net.zakkak.morning.llm;

import java.util.List;

import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * The input of the summary call (004 research R5). Titles and reasons are redacted and untrusted.
 *
 * <p>Registered for reflection with everything reachable from it, because JSON reading or
 * writing starts here; a new type outside this graph needs the same annotation (ADR-0011).
 */
@RegisterForReflection(registerFullHierarchy = true)
public record SummaryInput(List<SummaryInputItem> items) {
}
