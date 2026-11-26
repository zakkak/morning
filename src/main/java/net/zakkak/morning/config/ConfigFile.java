package net.zakkak.morning.config;

import jakarta.validation.Valid;
import io.quarkus.runtime.annotations.RegisterForReflection;
import jakarta.validation.constraints.NotNull;

/** The YAML document root. Exists so that error paths start with {@code morning.}. */
@RegisterForReflection(registerFullHierarchy = true)
record ConfigFile(@NotNull @Valid MorningConfig morning) {
}
