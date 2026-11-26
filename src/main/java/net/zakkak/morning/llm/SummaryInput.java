package net.zakkak.morning.llm;

import java.util.List;
import io.quarkus.runtime.annotations.RegisterForReflection;

/** The input of the summary call (004 research R5). Titles and reasons are redacted and untrusted. */
@RegisterForReflection(registerFullHierarchy = true)
public record SummaryInput(List<SummaryInputItem> items) {
}
