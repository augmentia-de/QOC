package de.augmentia.qoc.workflowrunner.runner;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

/**
 * Parses HITL deadlines from node data. Supported forms:
 * <ul>
 *   <li>ISO instant: {@code 2026-12-31T23:59:59Z}</li>
 *   <li>duration: {@code 30m}, {@code 2h}, {@code 1d}</li>
 *   <li>number: seconds from now</li>
 * </ul>
 * The field names are {@code deadline}, {@code deadlineAt} or {@code timeout}.
 */
public final class HitlDeadline {

    private HitlDeadline() {
    }

    public static Optional<Instant> resolve(Map<String, Object> fields, Instant now) {
        if (fields == null) return Optional.empty();
        Object raw = fields.get("deadline");
        if (raw == null) raw = fields.get("deadlineAt");
        if (raw == null) raw = fields.get("timeout");
        if (raw == null) return Optional.empty();
        Instant base = now == null ? Instant.now() : now;
        if (raw instanceof Number number) {
            long seconds = Math.max(0, number.longValue());
            return Optional.of(base.plusSeconds(seconds));
        }
        String value = String.valueOf(raw).trim();
        if (value.isEmpty()) return Optional.empty();
        try {
            return Optional.of(Instant.parse(value));
        } catch (java.time.format.DateTimeParseException ignored) {
            // fall through to duration
        }
        try {
            return Optional.of(base.plus(parseDuration(value)));
        } catch (IllegalArgumentException ignored) {
            return Optional.empty();
        }
    }

    public static boolean expired(Instant deadline, Instant now) {
        return deadline != null && now != null && !now.isBefore(deadline);
    }

    private static Duration parseDuration(String value) {
        char unit = value.charAt(value.length() - 1);
        long amount;
        try {
            amount = Long.parseLong(value.substring(0, value.length() - 1));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("invalid duration: " + value, e);
        }
        if (amount < 0) throw new IllegalArgumentException("negative duration: " + value);
        return switch (Character.toLowerCase(unit)) {
            case 's' -> Duration.ofSeconds(amount);
            case 'm' -> Duration.ofMinutes(amount);
            case 'h' -> Duration.ofHours(amount);
            case 'd' -> Duration.ofDays(amount);
            default -> throw new IllegalArgumentException("unsupported duration unit: " + value);
        };
    }
}
