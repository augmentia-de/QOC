package de.augmentia.oc.engine.core.contract.hook;

import de.augmentia.oc.engine.core.contract.provider.ModelEvent;
import de.augmentia.oc.engine.core.contract.provider.ModelRequest;
import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.SessionId;

import java.util.List;

/**
 * Immutable contexts passed to {@link EngineHook}s. Hooks that need to change
 * data return a {@link HookResult.Replace}; the caller applies it.
 */
public final class HookContexts {

    private HookContexts() {
    }

    public record BeforeAgent(SessionId sessionId, AgentId agentId, String prompt) {
    }

    public record AfterAgent(SessionId sessionId, AgentId agentId, String response) {
    }

    public record BeforeModelCall(SessionId sessionId, AgentId agentId, ModelRequest request) {
        public BeforeModelCall {
            if (request == null) throw new IllegalArgumentException("request must not be null");
        }
    }

    public record AfterModelCall(SessionId sessionId, AgentId agentId, ModelRequest request,
                                 List<ModelEvent> events) {
        public AfterModelCall {
            if (request == null) throw new IllegalArgumentException("request must not be null");
            events = events == null ? List.of() : List.copyOf(events);
        }
    }
}
