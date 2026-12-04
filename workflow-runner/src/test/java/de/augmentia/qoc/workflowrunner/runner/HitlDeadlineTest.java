package de.augmentia.qoc.workflowrunner.runner;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HitlDeadlineTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    @Test
    void resolvesIsoDurationAndSeconds() {
        assertEquals(Instant.parse("2026-02-01T00:00:00Z"),
                HitlDeadline.resolve(Map.of("deadline", "2026-02-01T00:00:00Z"), NOW).orElseThrow());
        assertEquals(NOW.plusSeconds(1800),
                HitlDeadline.resolve(Map.of("timeout", "30m"), NOW).orElseThrow());
        assertEquals(NOW.plusSeconds(7200),
                HitlDeadline.resolve(Map.of("timeout", "2h"), NOW).orElseThrow());
        assertEquals(NOW.plusSeconds(42),
                HitlDeadline.resolve(Map.of("deadline", 42), NOW).orElseThrow());
        assertTrue(HitlDeadline.resolve(Map.of(), NOW).isEmpty());
        assertTrue(HitlDeadline.resolve(Map.of("timeout", "nonsense"), NOW).isEmpty());
    }

    @Test
    void expiryIsInclusive() {
        assertTrue(HitlDeadline.expired(NOW, NOW));
        assertFalse(HitlDeadline.expired(NOW.plusSeconds(1), NOW));
        assertFalse(HitlDeadline.expired(null, NOW));
    }
}
