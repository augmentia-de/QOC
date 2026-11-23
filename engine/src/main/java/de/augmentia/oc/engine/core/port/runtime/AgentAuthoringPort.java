package de.augmentia.oc.engine.core.port.runtime;

import java.util.List;

/**
 * Port for runtime agent authoring ({@code agent_create} / {@code agent_list}).
 *
 * <p>The core engine only knows this neutral contract. Quarkus wires its
 * agent catalogue through an adapter, and the agent-authoring addon supplies
 * the tools. Without the addon no authoring tools are registered.</p>
 */
public interface AgentAuthoringPort {

    /** Neutral view of an agent definition accepted by {@link #define}. */
    record AgentDefinition(
            String name,
            String system,
            boolean hidden,
            String mode,
            int maxSteps,
            List<String> toolAllow,
            List<String> toolDeny,
            AgentSkills skills) {

        public AgentDefinition {
            if (name == null || name.isBlank()) throw new IllegalArgumentException("agent name must not be blank");
            if (toolAllow == null) toolAllow = List.of("*");
            if (toolDeny == null) toolDeny = List.of();
        }
    }

    /** Neutral view of the skill filter configured for a new agent. */
    record AgentSkills(boolean enabled, List<String> allow, List<String> deny, int max, String prompt) {
        public AgentSkills {
            if (allow == null) allow = List.of();
            if (deny == null) deny = List.of();
            if (prompt == null || prompt.isBlank()) prompt = "top-k";
        }
    }

    /** Neutral view of an agent in the catalogue. */
    record AgentInfo(String id, String name, boolean hidden) {}

    /** Defines (or replaces) an agent. */
    void define(AgentDefinition definition);

    /** Lists all known agents. */
    List<AgentInfo> list();

    /** Whether the named agent may be used as a subagent. */
    boolean isSubagent(String name);

    /** Persists a rendered agent definition in the requested mode. */
    void persist(String name, String markdown, String mode);
}
