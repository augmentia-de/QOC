package de.augmentia.qoc.team.port;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.Principal;

/**
 * Optional host port for skills. A host that has no skill subsystem leaves
 * this port unsatisfied; packs that declare skills then fail validation
 * instead of silently dropping content.
 */
public interface SkillDirectory {

    /** Creates a skill owned by the given agent and returns its host id. */
    String create(SkillDefinition skill, Principal principal);
}
