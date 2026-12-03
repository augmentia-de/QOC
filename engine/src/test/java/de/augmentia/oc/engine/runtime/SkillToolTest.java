package de.augmentia.oc.engine.runtime;

import de.augmentia.oc.engine.core.contract.tool.ToolContext;
import de.augmentia.oc.engine.core.contract.tool.ToolOutcome;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.CallId;
import de.augmentia.oc.engine.core.model.Effect;
import de.augmentia.oc.engine.core.model.MessageId;
import de.augmentia.oc.engine.core.model.Rule;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.model.SkillId;
import de.augmentia.oc.engine.runtime.skill.Skill;
import de.augmentia.oc.engine.runtime.skill.SkillCatalog;
import de.augmentia.oc.engine.runtime.tool.skill.SkillTool;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SkillToolTest {

    @Test
    void loadsTheSkillContent() {
        SkillCatalog catalog = SkillCatalog.of(List.of(skill("commit", "use when committing")));
        ToolOutcome outcome = execute(catalog, List.of(), "commit");

        assertThat(outcome).isInstanceOf(ToolOutcome.Ok.class);
        assertThat(text(outcome)).contains("<skill_content name=\"commit\">").contains("# Skill: commit");
    }

    @Test
    void listShowsEverySkillIncludingHiddenOnes() {
        SkillCatalog catalog = SkillCatalog.of(List.of(
                skill("visible", "visible skill"),
                new Skill(SkillId.parse("hidden"), "hidden", "hidden skill", "body",
                        Path.of("/skills/hidden"), List.of(), false)));

        ToolOutcome outcome = executeList(catalog, List.of());

        assertThat(text(outcome)).contains("visible: visible skill");
        assertThat(text(outcome)).contains("hidden (hidden): hidden skill");
    }

    @Test
    void listOmitsSkillsDeniedForTheAgent() {
        SkillCatalog catalog = SkillCatalog.of(List.of(
                skill("visible", "visible skill"),
                skill("blocked", "blocked skill")));

        ToolOutcome outcome = executeList(catalog, List.of(new Rule("skill", "blocked", Effect.DENY)));

        assertThat(text(outcome)).contains("visible");
        assertThat(text(outcome)).doesNotContain("blocked");
    }

    @Test
    void unknownSkillIsAToolError() {
        assertThat(execute(SkillCatalog.empty(), List.of(), "missing"))
                .isInstanceOf(ToolOutcome.Failed.class);
    }

    @Test
    void deniedSkillIsAToolError() {
        SkillCatalog catalog = SkillCatalog.of(List.of(skill("commit", "commit")));
        ToolOutcome outcome = execute(catalog, List.of(new Rule("skill", "commit", Effect.DENY)), "commit");

        assertThat(outcome).isInstanceOf(ToolOutcome.Failed.class);
        assertThat(((ToolOutcome.Failed) outcome).error().message()).contains("not allowed");
    }

    @Test
    void skillWithoutDescriptionIsStillLoadable() {
        SkillCatalog catalog = SkillCatalog.of(List.of(skill("hidden", "")));
        assertThat(execute(catalog, List.of(), "hidden")).isInstanceOf(ToolOutcome.Ok.class);
    }

    @Test
    void rulesComeFromTheCallContext() {
        SkillCatalog catalog = SkillCatalog.of(List.of(skill("commit", "commit")));
        var definition = SkillTool.definition(catalog);
        ToolContext denied = context(List.of(new Rule("skill", "commit", Effect.DENY)));
        ToolContext allowed = context(List.of());

        assertThat(execute(definition, denied, "commit")).isInstanceOf(ToolOutcome.Failed.class);
        assertThat(execute(definition, allowed, "commit")).isInstanceOf(ToolOutcome.Ok.class);
    }

    private static ToolOutcome executeList(SkillCatalog catalog, List<Rule> rules) {
        return SkillTool.listDefinition(catalog).execute().execute(
                JsonValue.of(Map.of()), context(rules));
    }

    private static ToolOutcome execute(SkillCatalog catalog, List<Rule> rules, String id) {
        return execute(SkillTool.definition(catalog), context(rules), id);
    }

    private static ToolOutcome execute(de.augmentia.oc.engine.core.contract.tool.ToolDefinition definition,
                                       ToolContext context, String id) {
        return definition.execute().execute(JsonValue.of(Map.of("id", JsonValue.of(id))), context);
    }

    private static ToolContext context(List<Rule> rules) {
        return new ToolContext(SessionId.create(), AgentId.create(), MessageId.create(), CallId.create(),
                null, de.augmentia.oc.engine.core.model.Principal.anonymous(),
                de.augmentia.oc.engine.core.port.world.ToolTokenService.disabled(), rules);
    }

    private static Skill skill(String id, String description) {
        return new Skill(SkillId.parse(id), id, description, "body", Path.of("/skills", id),
                List.of(), true);
    }

    private static String text(ToolOutcome outcome) {
        return ((de.augmentia.oc.engine.core.model.ToolContent.TextItem)
                ((ToolOutcome.Ok) outcome).result().content().getFirst()).text();
    }
}
