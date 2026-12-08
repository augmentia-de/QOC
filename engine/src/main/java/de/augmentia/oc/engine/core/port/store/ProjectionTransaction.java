package de.augmentia.oc.engine.core.port.store;

import de.augmentia.oc.engine.core.model.Message;
import de.augmentia.oc.engine.core.model.SessionId;

/**
 * Connection-bound projection write used by an atomic
 * {@link AtomicProjectionJournal}. Implementations must write through the
 * journal's transaction, not through a second connection.
 */
@FunctionalInterface
public interface ProjectionTransaction {

    void insert(SessionId session, Message message);
}
