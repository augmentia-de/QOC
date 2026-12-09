package de.augmentia.oc.engine.adapter.langchain4j.skills;

import de.augmentia.oc.engine.adapter.langchain4j.support.InvocationContexts;
import de.augmentia.oc.engine.adapter.langchain4j.tools.ToolSpecifications;
import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.core.contract.tool.ToolOptions;
import de.augmentia.oc.engine.core.contract.tool.ToolOutcome;
import de.augmentia.oc.engine.core.contract.tool.ToolResult;
import de.augmentia.oc.engine.core.json.Json;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.SessionError;
import de.augmentia.oc.engine.core.model.ToolName;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.invocation.InvocationContext;
import dev.langchain4j.service.tool.ToolExecutor;
import dev.langchain4j.service.tool.ToolProvider;
import dev.langchain4j.service.tool.ToolProviderRequest;
import dev.langchain4j.service.tool.ToolProviderResult;
import dev.langchain4j.skills.Skill;

import java.util.ArrayList;
import java.util.List;

/**
 * Maps the tools an activated LangChain4j skill contributes onto QOC
 * {@link ToolDefinition}s.
 *
 * <p>The resulting definitions are registered by the host (for example via
 * {@code SkillToolScope}); execution still goes through QOC's {@code ToolRuntime}
 * with permission, journal and bounding. Only the executor implementation is
 * LangChain4j's.</p>
 */
public final class LangChain4jSkillTools {

    private LangChain4jSkillTools() {
    }

    public static List<ToolDefinition> definitions(Skill skill) {
        if (skill == null || skill.toolProviders().isEmpty()) return List.of();
        InvocationContext invocation = InvocationContexts.minimal(
                "de.augmentia.oc.engine.adapter.langchain4j.skills.SkillTools", "activate",
                List.of(skill.name()));
        ToolProviderRequest request = ToolProviderRequest.builder()
                .invocationContext(invocation)
                .userMessage(UserMessage.from(""))
                .build();
        List<ToolDefinition> definitions = new ArrayList<>();
        for (ToolProvider provider : skill.toolProviders()) {
            ToolProviderResult result = provider.provideTools(request);
            if (result == null) continue;
            result.tools().forEach((specification, executor) ->
                    definitions.add(toDefinition(specification, executor, invocation)));
        }
        return List.copyOf(definitions);
    }

    private static ToolDefinition toDefinition(ToolSpecification specification,
                                               ToolExecutor executor,
                                               InvocationContext invocation) {
        return new ToolDefinition(
                new ToolName(specification.name()),
                specification.description(),
                ToolSpecifications.toSchema(specification.parameters()),
                Option.none(),
                (input, context) -> {
                    try {
                        String text = executor.execute(ToolExecutionRequest.builder()
                                .name(specification.name())
                                .arguments(Json.encode(input))
                                .build(), invocation.chatMemoryId());
                        return new ToolOutcome.Ok(ToolResult.of(text == null ? "" : text));
                    } catch (RuntimeException e) {
                        return new ToolOutcome.Failed(new SessionError.ToolExecutionError(
                                specification.name(),
                                e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
                    }
                },
                ToolOptions.defaults());
    }
}
