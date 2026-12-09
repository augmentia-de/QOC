package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.model.Effect;
import de.augmentia.oc.engine.core.model.Rule;
import de.augmentia.oc.engine.core.port.runtime.AgentAuthoringPort;

import java.util.ArrayList;
import java.util.List;

/**
 * Adapts the Quarkus {@link AgentCatalogue} to the neutral engine
 * {@link AgentAuthoringPort} used by the agent-authoring addon.
 */
public final class AgentCatalogueAuthoringPort implements AgentAuthoringPort {

    private final AgentCatalogue catalogue;

    public AgentCatalogueAuthoringPort(AgentCatalogue catalogue) {
        if (catalogue == null) throw new IllegalArgumentException("catalogue must not be null");
        this.catalogue = catalogue;
    }

    @Override
    public void define(AgentDefinition definition) {
        EngineConfig.AgentSkillsConfig skills = definition.skills() == null ? null
                : new EngineConfig.AgentSkillsConfig(
                        definition.skills().enabled(),
                        definition.skills().allow(),
                        definition.skills().deny(),
                        definition.skills().max(),
                        definition.skills().prompt(),
                        List.of(), null);
        EngineConfig.AgentConfig config = new EngineConfig.AgentConfig(
                definition.name(), definition.system(), definition.hidden(), definition.mode(),
                null, definition.maxSteps(), definition.toolAllow(), definition.toolDeny(),
                List.of(new Rule("*", "*", Effect.ALLOW)), List.of("*"));
        catalogue.define(definition.name(), config, skills);
    }

    @Override
    public List<AgentInfo> list() {
        List<AgentInfo> out = new ArrayList<>();
        for (AgentCatalogue.AgentDto dto : catalogue.list()) {
            out.add(new AgentInfo(dto.id(), dto.name(), dto.hidden()));
        }
        return out;
    }

    @Override
    public boolean isSubagent(String name) {
        return catalogue.isSubagent(name);
    }

    @Override
    public void persist(String name, String markdown, String mode) {
        catalogue.persistAgent(name, markdown, mode);
    }
}
