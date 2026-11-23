package net.zakkak.morning.cli;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;

/**
 * The run's clock. {@code morning.clock.fixed} (an ISO-8601 instant) pins it, so that end-to-end
 * tests against recorded fixtures get stable windows; it is not meant for normal use.
 */
@ApplicationScoped
public class ClockProducer {

    @ConfigProperty(name = "morning.clock.fixed")
    Optional<String> fixed;

    @Produces
    @Singleton
    Clock clock() {
        return fixed.map(f -> Clock.fixed(Instant.parse(f), java.time.ZoneOffset.UTC)).orElse(Clock.systemUTC());
    }
}
