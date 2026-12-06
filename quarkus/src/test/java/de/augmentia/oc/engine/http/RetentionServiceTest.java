package de.augmentia.oc.engine.http;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RetentionServiceTest {

    @Test
    void auditPurgeNeverOutpacesSessionRetention() {
        assertEquals(7, RetentionService.effectiveAuditDays(2, 7));
        assertEquals(30, RetentionService.effectiveAuditDays(30, 7));
        assertEquals(1, RetentionService.effectiveAuditDays(0, 0));
    }

    @Test
    void cutoffUsesTheSaferOfBothRetentionWindows() {
        Instant now = Instant.parse("2026-12-05T12:00:00Z");
        assertEquals(now.minus(Duration.ofDays(7)), RetentionService.auditCutoff(now, 2, 7));
        assertEquals(now.minus(Duration.ofDays(30)), RetentionService.auditCutoff(now, 30, 7));
    }
}
