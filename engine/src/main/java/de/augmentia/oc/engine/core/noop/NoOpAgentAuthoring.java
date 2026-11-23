package de.augmentia.oc.engine.core.noop;

import de.augmentia.oc.engine.core.port.runtime.AgentAuthoringPort;

import java.util.List;

/** No-op agent authoring: no agents can be defined or listed. */
public final class NoOpAgentAuthoring implements AgentAuthoringPort {

    public static final NoOpAgentAuthoring INSTANCE = new NoOpAgentAuthoring();

    private NoOpAgentAuthoring() {}

    @Override public void define(AgentDefinition definition) {
        throw new UnsupportedOperationException("agent authoring is not available");
    }

    @Override public List<AgentInfo> list() {
        return List.of();
    }

    @Override public boolean isSubagent(String name) {
        return false;
    }

    @Override public void persist(String name, String markdown, String mode) {
        throw new UnsupportedOperationException("agent authoring is not available");
    }
}
