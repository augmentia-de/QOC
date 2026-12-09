package de.augmentia.oc.engine.adapter.langchain4j.skills;

import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.core.contract.tool.ToolOutcome;
import de.augmentia.oc.engine.core.json.JsonValue;

import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import dev.langchain4j.model.chat.request.json.JsonStringSchema;
import dev.langchain4j.service.tool.ToolExecutor;
import dev.langchain4j.service.tool.ToolProvider;
import dev.langchain4j.service.tool.ToolProviderResult;
import dev.langchain4j.skills.DefaultSkill;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class LangChain4jSkillToolsTest {

    @Test
    void mapsToolProvidersToQocDefinitions() {
        ToolSpecification specification = ToolSpecification.builder()
                .name("skill_tool")
                .description("does something")
                .parameters(JsonObjectSchema.builder()
                        .addProperty("x", new JsonStringSchema())
                        .required("x")
                        .build())
                .build();
        ToolExecutor executor = (request, memoryId) -> "executed:" + request.arguments();
        ToolProvider provider = request -> new ToolProviderResult(Map.of(specification, executor));
        dev.langchain4j.skills.Skill skill = DefaultSkill.builder()
                .name("skill-with-tools")
                .description("d")
                .content("c")
                .toolProviders(provider)
                .build();

        List<ToolDefinition> definitions = LangChain4jSkillTools.definitions(skill);

        assertThat(definitions).hasSize(1);
        ToolDefinition definition = definitions.getFirst();
        assertThat(definition.effectiveName()).isEqualTo("skill_tool");
        ToolOutcome outcome = definition.execute().execute(
                JsonValue.of(Map.of("x", JsonValue.of("1"))), null);
        assertThat(outcome).isInstanceOf(ToolOutcome.Ok.class);
        assertThat(((ToolOutcome.Ok) outcome).result().content().getFirst().toString())
                .contains("executed:").contains("1");
    }

    @Test
    void ignoresSkillsWithoutTools() {
        dev.langchain4j.skills.Skill skill = DefaultSkill.builder()
                .name("plain").description("d").content("c").build();

        assertThat(LangChain4jSkillTools.definitions(skill)).isEmpty();
        assertThat(LangChain4jSkillTools.definitions(null)).isEmpty();
    }

    @Test
    void executorFailuresBecomeFailedOutcome() {
        ToolSpecification specification = ToolSpecification.builder()
                .name("broken_tool").description("fails").build();
        ToolExecutor executor = (request, memoryId) -> {
            throw new IllegalStateException("executor down");
        };
        ToolProvider provider = request -> new ToolProviderResult(Map.of(specification, executor));
        dev.langchain4j.skills.Skill skill = DefaultSkill.builder()
                .name("broken").description("d").content("c").toolProviders(provider).build();

        ToolOutcome outcome = LangChain4jSkillTools.definitions(skill).getFirst()
                .execute().execute(JsonValue.of(Map.of()), null);

        assertThat(outcome).isInstanceOf(ToolOutcome.Failed.class);
        assertThat(((ToolOutcome.Failed) outcome).error().message()).contains("executor down");
    }
}
