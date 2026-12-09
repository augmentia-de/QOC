package de.augmentia.oc.engine.http;

import java.util.Locale;

/**
 * Deployment mode of this engine process.
 *
 * <p>QOC currently uses process-local state for live events, HITL wakeups and
 * workflow run control. Running two writers against the same database would
 * silently split those paths, so {@code multi} is rejected until the durable
 * coordination work is complete. Operators get an explicit error instead of a
 * half-working HA setup.</p>
 */
public enum InstanceMode {

    SINGLE,
    MULTI;

    public static InstanceMode parse(String value) {
        if (value == null || value.isBlank()) return SINGLE;
        return switch (value.trim().toLowerCase(Locale.ROOT)) {
            case "single" -> SINGLE;
            case "multi" -> throw new IllegalStateException(
                    "engine.instance.mode=multi is not supported: live events, HITL wakeups "
                            + "and workflow run control are process-local. Run one instance "
                            + "per database or wait for durable coordination.");
            default -> throw new IllegalArgumentException(
                    "unknown engine.instance.mode: " + value);
        };
    }
}
