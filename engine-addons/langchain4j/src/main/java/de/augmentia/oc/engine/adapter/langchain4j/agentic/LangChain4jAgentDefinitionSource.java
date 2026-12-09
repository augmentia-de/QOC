package de.augmentia.oc.engine.adapter.langchain4j.agentic;

import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.port.runtime.AgentDefinitionSource;

import dev.langchain4j.agentic.declarative.ParallelAgent;
import dev.langchain4j.agentic.declarative.SequenceAgent;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads LangChain4j declarative agents ({@code @SequenceAgent},
 * {@code @ParallelAgent}) into neutral QOC agent definitions.
 *
 * <p>In LangChain4j these annotations sit on interface <em>methods</em>, so the
 * source scans the methods of explicitly registered interfaces - there is no
 * class-path scan. The annotation is a fallback description; Markdown/settings
 * configuration always wins when both exist.</p>
 */
public final class LangChain4jAgentDefinitionSource implements AgentDefinitionSource {

    private final List<Class<?>> annotatedInterfaces;

    public LangChain4jAgentDefinitionSource(List<Class<?>> annotatedInterfaces) {
        this.annotatedInterfaces = annotatedInterfaces == null ? List.of() : List.copyOf(annotatedInterfaces);
    }

    @Override
    public List<AgentDefinition> definitions() {
        List<AgentDefinition> definitions = new ArrayList<>();
        for (Class<?> type : annotatedInterfaces) {
            definitions.addAll(definitions(type));
        }
        return List.copyOf(definitions);
    }

    /** Returns the definitions of all annotated methods of one interface. */
    public static List<AgentDefinition> definitions(Class<?> type) {
        if (type == null) return List.of();
        List<AgentDefinition> definitions = new ArrayList<>();
        for (Method method : type.getDeclaredMethods()) {
            AgentDefinition definition = definition(method);
            if (definition != null) definitions.add(definition);
        }
        return List.copyOf(definitions);
    }

    /** Returns the definition for one annotated method, or {@code null}. */
    public static AgentDefinition definition(Method method) {
        if (method == null) return null;
        SequenceAgent sequence = method.getAnnotation(SequenceAgent.class);
        if (sequence != null) {
            return new AgentDefinition(sequence.name(), sequence.description(),
                    outputKey(sequence.outputKey()), subAgents(sequence.subAgents()), "sequence");
        }
        ParallelAgent parallel = method.getAnnotation(ParallelAgent.class);
        if (parallel != null) {
            return new AgentDefinition(parallel.name(), parallel.description(),
                    outputKey(parallel.outputKey()), subAgents(parallel.subAgents()), "parallel");
        }
        return null;
    }

    /** Lists the declarative annotations present on the type (diagnostics). */
    public static List<String> annotationNames(Class<?> type) {
        List<String> names = new ArrayList<>();
        if (type == null) return names;
        for (Method method : type.getDeclaredMethods()) {
            for (Annotation annotation : method.getAnnotations()) {
                String name = annotation.annotationType().getSimpleName();
                if (name.endsWith("Agent")) names.add(name);
            }
        }
        return List.copyOf(names);
    }

    private static Option<String> outputKey(String outputKey) {
        return outputKey == null || outputKey.isBlank() ? Option.none() : Option.some(outputKey);
    }

    private static List<String> subAgents(Class<?>[] subAgents) {
        if (subAgents == null) return List.of();
        List<String> names = new ArrayList<>();
        for (Class<?> subAgent : subAgents) {
            if (subAgent != null) names.add(subAgent.getSimpleName());
        }
        return List.copyOf(names);
    }
}
