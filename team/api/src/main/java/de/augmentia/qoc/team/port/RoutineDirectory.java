package de.augmentia.qoc.team.port;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.Principal;

/**
 * Optional host port for routines. Routines from a pack are always created
 * disabled; a host without a scheduler leaves this port unsatisfied.
 */
public interface RoutineDirectory {

    String create(RoutineDefinition routine, Principal principal);
}
