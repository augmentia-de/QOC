package de.augmentia.qoc.team.port;

import de.augmentia.oc.engine.core.model.MessageId;
import de.augmentia.oc.engine.core.model.ProjectId;

/**
 * Host port for the message store. Used by hiring evidence: only messages
 * written by the person in the same project count.
 */
public interface MessageDirectory {

    /** Whether {@code id} is a message of the person in project {@code project}. */
    boolean isPersonMessage(MessageId id, ProjectId project);
}
