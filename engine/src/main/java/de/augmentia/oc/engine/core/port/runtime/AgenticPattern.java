package de.augmentia.oc.engine.core.port.runtime;

import java.util.List;
import java.util.Map;

/**
 * Optional agentic-pattern port. A pattern orchestrates several agents over a
 * neutral interface; implementations (for example the LangChain4j patterns
 * addon) never expose their framework types to the engine.
 *
 * <p>The run truth stays the QOC journal: a pattern receives agent references
 * that the host maps to QOC (kind) sessions, and it returns only the aggregated
 * output. Any internal scope is discarded after the run.</p>
 */
public interface AgenticPattern {

    Descriptor descriptor();

    Result run(Request request);

    record Descriptor(String name, String description, List<String> inputs, List<String> outputs) {
        public Descriptor {
            if (name == null || name.isBlank()) throw new IllegalArgumentException("name must not be blank");
            if (description == null) description = "";
            inputs = inputs == null ? List.of() : List.copyOf(inputs);
            outputs = outputs == null ? List.of() : List.copyOf(outputs);
        }
    }

    /** Invokes one agent (QOC session) with an input and returns its text output. */
    @FunctionalInterface
    interface Agent {
        String invoke(String agentRef, String input);
    }

    record Request(String input, List<String> agents, Agent invoker) {
        public Request {
            if (input == null) input = "";
            agents = agents == null ? List.of() : List.copyOf(agents);
            if (invoker == null) throw new IllegalArgumentException("invoker must not be null");
        }
    }

    record Result(String output, Map<String, String> agentOutputs) {
        public Result {
            if (output == null) output = "";
            agentOutputs = agentOutputs == null ? Map.of() : Map.copyOf(agentOutputs);
        }
    }
}
