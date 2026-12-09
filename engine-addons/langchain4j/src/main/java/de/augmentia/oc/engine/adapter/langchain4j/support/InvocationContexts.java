package de.augmentia.oc.engine.adapter.langchain4j.support;

import dev.langchain4j.invocation.InvocationContext;
import dev.langchain4j.invocation.InvocationParameters;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Builds the minimal LangChain4j {@link InvocationContext} required by LC APIs
 * that expect an AI-service invocation. QOC is not an LC AI service, so the
 * fields only identify the QOC port call; they are never used for routing.
 */
public final class InvocationContexts {

    private InvocationContexts() {
    }

    public static InvocationContext minimal(String interfaceName, String methodName, List<Object> arguments) {
        return InvocationContext.builder()
                .invocationId(UUID.randomUUID())
                .interfaceName(interfaceName == null ? "qoc" : interfaceName)
                .methodName(methodName == null ? "call" : methodName)
                .methodArguments(arguments == null ? List.of() : List.copyOf(arguments))
                .chatMemoryId("qoc")
                .invocationParameters(InvocationParameters.from(Map.of()))
                .timestamp(Instant.now())
                .build();
    }
}
