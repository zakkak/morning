package net.zakkak.morning.cache;

import java.time.Instant;

/** A section's last failure (004 research R2). {@code message} is what stderr showed; it holds no secrets. */
public record LastError(Instant at, String message) {
}
