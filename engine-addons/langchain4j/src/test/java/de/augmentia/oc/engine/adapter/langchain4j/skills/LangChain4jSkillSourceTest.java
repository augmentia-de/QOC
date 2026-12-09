package de.augmentia.oc.engine.adapter.langchain4j.skills;

import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.SkillDescriptor;
import de.augmentia.oc.engine.core.model.SkillResourceRef;

import dev.langchain4j.skills.DefaultSkill;
import dev.langchain4j.skills.DefaultSkillResource;
import dev.langchain4j.skills.Skill;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LangChain4jSkillSourceTest {

    private static Skill skill() {
        return DefaultSkill.builder()
                .name("java-helper")
                .description("Helps with Java")
                .content("# Java helper\nUse when writing Java.")
                .resources(List.of(
                        DefaultSkillResource.builder()
                                .relativePath("scripts/run.sh")
                                .content("echo hi")
                                .build()))
                .build();
    }

    @Test
    void listsAndFindsSkills() {
        LangChain4jSkillSource source = new LangChain4jSkillSource(List.of(skill()));

        List<SkillDescriptor> descriptors = source.list();
        assertThat(descriptors).hasSize(1);
        assertThat(descriptors.getFirst().name()).isEqualTo("java-helper");
        assertThat(descriptors.getFirst().description()).isEqualTo("Helps with Java");
        assertThat(descriptors.getFirst().content()).contains("# Java helper");
        assertThat(descriptors.getFirst().root()).isEqualTo(Option.none());

        assertThat(source.get("java-helper").isPresent()).isTrue();
        assertThat(source.get("missing").isEmpty()).isTrue();
        assertThat(source.get(null).isEmpty()).isTrue();
    }

    @Test
    void mapsResources() {
        LangChain4jSkillSource source = new LangChain4jSkillSource(List.of(skill()));

        List<SkillResourceRef> resources = source.resources("java-helper");

        assertThat(resources).containsExactly(new SkillResourceRef("scripts/run.sh", "echo hi"));
        assertThat(source.resources("missing")).isEmpty();
        assertThat(source.resources(null)).isEmpty();
    }

    @Test
    void emptySource() {
        LangChain4jSkillSource source = new LangChain4jSkillSource(null);

        assertThat(source.list()).isEmpty();
        assertThat(source.skills()).isEmpty();
    }
}
