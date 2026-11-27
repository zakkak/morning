package net.zakkak.morning.cli;

import java.util.HashMap;
import java.util.Map;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;

/**
 * For {@code *IT} classes: the launch tests set {@code morning.*} system properties in the test
 * JVM (WireMock URLs, the cache directory, the clock), but Quarkus forwards only {@code quarkus.*}
 * ones to a launched artifact. Quarkus starts test resources for each launch, so this returns the
 * current values and they reach the native executable as {@code -D} arguments.
 */
public class ForwardTestProperties implements QuarkusTestResourceLifecycleManager {

    @Override
    public Map<String, String> start() {
        Map<String, String> forwarded = new HashMap<>();
        for (String name : System.getProperties().stringPropertyNames()) {
            if (name.startsWith("morning.") || name.equals("user.home")) {
                forwarded.put(name, System.getProperty(name));
            }
        }
        return forwarded;
    }

    @Override
    public void stop() {
    }
}
