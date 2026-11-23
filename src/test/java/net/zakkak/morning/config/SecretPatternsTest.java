package net.zakkak.morning.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SecretPatternsTest {

    private static final String GHP = "ghp_" + "a".repeat(36);
    private static final String PAT = "github_pat_" + "B".repeat(30);
    private static final String ANT = "sk-ant-" + "c".repeat(30);

    @Test
    void redactsEveryKnownShape() {
        String text = "token " + GHP + " pat " + PAT + " key " + ANT + " end";
        assertTrue(SecretPatterns.containsSecret(text));
        String redacted = SecretPatterns.redact(text);
        assertEquals("token [REDACTED] pat [REDACTED] key [REDACTED] end", redacted);
        assertFalse(SecretPatterns.containsSecret(redacted));
    }

    @Test
    void leavesOrdinaryTextAlone() {
        String log = "[ERROR] Tests run: 3, Failures: 1 ghp_short sk-ant-x";
        assertEquals(log, SecretPatterns.redact(log));
        assertFalse(SecretPatterns.containsSecret(log));
        assertNull(SecretPatterns.redact(null));
    }
}
