package de.augmentia.qoc.persistence.spring;

import org.springframework.ai.session.EventType;

/**
 * Maps QOC event type names ({@code SessionEvent} record simple names such as
 * {@code ExecutionStarted}) to stable Spring AI {@link EventType} names
 * ({@code QOC.EXECUTION_STARTED}).
 *
 * <p>Names are a persisted contract: once an event type has been written it
 * must never be renamed. The full mapping table is maintained in
 * {@code docs/migration/event-types.md}.</p>
 */
public final class QocEventTypes {

    /** Prefix of every QOC domain event in the Spring session log. */
    public static final String PREFIX = "QOC.";

    private QocEventTypes() {
    }

    /**
     * The Spring event type for a QOC type name.
     *
     * @throws IllegalArgumentException if the name is blank or the mapped name
     *         exceeds {@link EventType#MAX_NAME_LENGTH}
     */
    public static EventType of(String qocType) {
        if (qocType == null || qocType.isBlank()) {
            throw new IllegalArgumentException("qocType must not be blank");
        }
        String name = PREFIX + snakeCase(qocType);
        if (name.length() > EventType.MAX_NAME_LENGTH) {
            throw new IllegalArgumentException(
                    "mapped event type '" + name + "' exceeds " + EventType.MAX_NAME_LENGTH + " characters");
        }
        return EventType.of(name);
    }

    /** Whether the Spring event type belongs to the QOC namespace. */
    public static boolean isQoc(EventType type) {
        return type != null && type.name().startsWith(PREFIX);
    }

    /** The snake-case suffix for a QOC type name, e.g. {@code InboxDelivered} → {@code INBOX_DELIVERED}. */
    public static String snakeCase(String simpleName) {
        StringBuilder out = new StringBuilder(simpleName.length() + 8);
        for (int i = 0; i < simpleName.length(); i++) {
            char c = simpleName.charAt(i);
            if (Character.isUpperCase(c) && i > 0 && Character.isLowerCase(simpleName.charAt(i - 1))) {
                out.append('_');
            }
            out.append(Character.toUpperCase(c));
        }
        return out.toString();
    }
}
