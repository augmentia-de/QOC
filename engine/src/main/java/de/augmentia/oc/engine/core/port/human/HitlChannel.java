package de.augmentia.oc.engine.core.port.human;

import de.augmentia.oc.engine.core.model.HumanTask;

/**
 * Notification channel for durable HITL tasks. Implementations must be
 * best-effort: a failing channel never blocks the workflow.
 */
public interface HitlChannel {

    String name();

    default void taskOpened(HumanTask task) {
    }

    default void taskDecided(HumanTask task) {
    }

    default void taskExpired(HumanTask task) {
    }
}
