package net.zakkak.morning.config;

import jakarta.validation.constraints.Min;

/** Top-level {@code llm} settings. The default budget is 30 calls per run (001 research R12; was 15). */
public record LlmSettings(Boolean enabled, @Min(0) Integer maxCalls) {

    public static final int DEFAULT_MAX_CALLS = 30;

    public static final LlmSettings DEFAULT = new LlmSettings(true, DEFAULT_MAX_CALLS);

    public LlmSettings {
        enabled = enabled == null ? Boolean.TRUE : enabled;
        maxCalls = maxCalls == null ? DEFAULT_MAX_CALLS : maxCalls;
    }
}
