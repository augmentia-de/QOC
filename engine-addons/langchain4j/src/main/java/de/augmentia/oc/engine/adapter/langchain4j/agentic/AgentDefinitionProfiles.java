package de.augmentia.oc.engine.adapter.langchain4j.agentic;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.port.runtime.AgentDefinitionSource.AgentDefinition;
import de.augmentia.oc.engine.runtime.context.AgentProfile;

import java.util.List;

/**
 * Converts neutral declarative definitions into runtime agent profiles.
 *
 * <p>Precedence follows the host contract: an existing Markdown/settings
 * profile always wins; the annotation only fills the gap.</p>
 */
public final class AgentDefinitionProfiles {

    private AgentDefinitionProfiles() {
    }

    public static AgentProfile toProfile(AgentDefinition definition, AgentId id) {
        if (definition == null) throw new IllegalArgumentException("definition must not be null");
        if (id == null) throw new IllegalArgumentException("id must not be null");
        return new AgentProfile(id, Option.some(definition.description()), 0, List.of());
    }

    /** Returns the configured profile, or the annotation-derived fallback. */
    public static AgentProfile resolve(AgentProfile configured, AgentDefinition definition, AgentId id) {
        return configured != null ? configured : toProfile(definition, id);
    }
}
