package de.augmentia.oc.engine.adapter.langchain4j.agentic;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.port.runtime.AgentDefinitionSource.AgentDefinition;
import de.augmentia.oc.engine.runtime.context.AgentProfile;

import dev.langchain4j.agentic.declarative.ParallelAgent;
import dev.langchain4j.agentic.declarative.SequenceAgent;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LangChain4jAgentDefinitionSourceTest {

    interface Writer {
        @SequenceAgent(name = "writer", description = "writes drafts", outputKey = "draft",
                subAgents = {Reviewer.class})
        String write(String input);
    }

    interface Reviewer {
        @ParallelAgent(name = "reviewer", description = "reviews drafts", subAgents = {Writer.class})
        String review(String input);

        String plain(String input);
    }

    interface Plain {
    }

    @Test
    void readsDeclarativeAnnotationsFromMethods() {
        LangChain4jAgentDefinitionSource source =
                new LangChain4jAgentDefinitionSource(List.of(Writer.class, Reviewer.class, Plain.class));

        List<AgentDefinition> definitions = source.definitions();

        assertThat(definitions).hasSize(2);
        assertThat(definitions.get(0).name()).isEqualTo("writer");
        assertThat(definitions.get(0).kind()).isEqualTo("sequence");
        assertThat(definitions.get(0).outputKey()).isEqualTo(Option.some("draft"));
        assertThat(definitions.get(0).subAgents()).containsExactly("Reviewer");
        assertThat(definitions.get(1).kind()).isEqualTo("parallel");
    }

    @Test
    void unannotatedTypesHaveNoDefinition() {
        assertThat(LangChain4jAgentDefinitionSource.definitions(Plain.class)).isEmpty();
        assertThat(LangChain4jAgentDefinitionSource.definitions(null)).isEmpty();
        assertThat(LangChain4jAgentDefinitionSource.definition(null)).isNull();
        assertThat(LangChain4jAgentDefinitionSource.annotationNames(Writer.class))
                .contains("SequenceAgent");
    }

    @Test
    void annotationProfileIsOnlyAFallback() {
        AgentDefinition definition =
                LangChain4jAgentDefinitionSource.definitions(Writer.class).getFirst();
        AgentId id = AgentId.create();

        AgentProfile fallback = AgentDefinitionProfiles.resolve(null, definition, id);
        assertThat(fallback.system()).isEqualTo(Option.some("writes drafts"));
        assertThat(fallback.maxSteps()).isZero();

        AgentProfile configured = new AgentProfile(id, Option.some("configured"), 5, List.of());
        assertThat(AgentDefinitionProfiles.resolve(configured, definition, id)).isSameAs(configured);
    }

    @Test
    void emptySource() {
        assertThat(new LangChain4jAgentDefinitionSource(null).definitions()).isEmpty();
    }
}
