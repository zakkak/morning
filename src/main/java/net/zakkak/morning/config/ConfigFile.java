package net.zakkak.morning.config;

import io.quarkus.runtime.annotations.RegisterForReflection;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

/**
 * The YAML document root. Exists so that error paths start with {@code morning.}.
 *
 * <p>Registered for reflection with everything reachable from it, because JSON reading or
 * writing starts here; a new type outside this graph needs the same annotation (ADR-0011).
 */
@RegisterForReflection(registerFullHierarchy = true)
record ConfigFile(@NotNull @Valid MorningConfig morning) {
}
