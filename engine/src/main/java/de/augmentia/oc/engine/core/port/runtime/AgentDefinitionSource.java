package de.augmentia.oc.engine.core.port.runtime;

import de.augmentia.oc.engine.core.model.Option;

import java.util.List;

/**
 * Optional source of declarative agent definitions (for example LangChain4j
 * annotated interfaces). The source only describes agents; loading precedence
 * and conversion into the runtime agent profile stay with the host.
 */
public interface AgentDefinitionSource {

    List<AgentDefinition> definitions();

    /** Neutral agent description; no framework types. */
    record AgentDefinition(String name, String description, Option<String> outputKey,
                           List<String> subAgents, String kind) {
        public AgentDefinition {
            if (name == null || name.isBlank()) throw new IllegalArgumentException("name must not be blank");
            if (description == null) description = "";
            if (outputKey == null) outputKey = Option.none();
            subAgents = subAgents == null ? List.of() : List.copyOf(subAgents);
            if (kind == null) kind = "agent";
        }
    }
}
