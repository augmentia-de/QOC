package de.augmentia.oc.engine.runtime;

import de.augmentia.oc.engine.runtime.skill.AgentSkillPolicy;
import de.augmentia.oc.engine.runtime.skill.SkillFilterOptions;
import de.augmentia.oc.engine.runtime.skill.SkillSelection;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AgentSkillPolicyTest {

    @Test
    void legacyArrayMapsToFixedMode() {
        AgentSkillPolicy policy = AgentSkillPolicy.legacyFixed(List.of("skill-loading-proof"));

        assertThat(policy).isNotNull();
        assertThat(policy.mode()).isEqualTo(AgentSkillPolicy.Mode.FIXED);
        assertThat(policy.fixed()).containsExactly("skill-loading-proof");
        assertThat(policy.selection("ignored").mode()).isEqualTo(SkillSelection.Mode.CORE);
    }

    @Test
    void emptyLegacyArrayKeepsGlobalBehaviour() {
        assertThat(AgentSkillPolicy.legacyFixed(List.of())).isNull();
        assertThat(AgentSkillPolicy.legacyFixed(null)).isNull();
    }

    @Test
    void topKUsesFixedSkillsAndQuery() {
        AgentSkillPolicy policy = AgentSkillPolicy.topK(
                List.of("fixed"), new SkillFilterOptions(true, "bm25", 3, 0.0, 0, List.of()), 4);

        SkillSelection selection = policy.selection("search text");

        assertThat(selection.mode()).isEqualTo(SkillSelection.Mode.TOP_K);
        assertThat(selection.ids()).containsExactly("fixed");
        assertThat(selection.query()).isEqualTo("search text");
        assertThat(selection.max()).isEqualTo(4);
    }

    @Test
    void modeAliasesAreStable() {
        assertThat(AgentSkillPolicy.modeFrom("core")).isEqualTo(AgentSkillPolicy.Mode.FIXED);
        assertThat(AgentSkillPolicy.modeFrom("fixed")).isEqualTo(AgentSkillPolicy.Mode.FIXED);
        assertThat(AgentSkillPolicy.modeFrom("top-k")).isEqualTo(AgentSkillPolicy.Mode.TOP_K);
        assertThat(AgentSkillPolicy.modeFrom("dynamic")).isEqualTo(AgentSkillPolicy.Mode.TOP_K);
        assertThat(AgentSkillPolicy.modeFrom("all")).isEqualTo(AgentSkillPolicy.Mode.ALL);
        assertThat(AgentSkillPolicy.modeFrom("none")).isEqualTo(AgentSkillPolicy.Mode.NONE);
    }

    @Test
    void disabledPolicySelectsNothingAndDeniesSkillTools() {
        AgentSkillPolicy policy = new AgentSkillPolicy(false, AgentSkillPolicy.Mode.ALL,
                List.of(), List.of(), List.of(), 0, SkillFilterOptions.defaults());

        assertThat(policy.selection("query").mode()).isEqualTo(SkillSelection.Mode.NONE);
        assertThat(policy.permissionRules())
                .anyMatch(rule -> "skill".equals(rule.action())
                        && "*".equals(rule.resource())
                        && rule.effect() == de.augmentia.oc.engine.core.model.Effect.DENY);
    }

    @Test
    void allowAndDenyCompileIntoOrderedPermissionRules() {
        AgentSkillPolicy policy = new AgentSkillPolicy(true, AgentSkillPolicy.Mode.TOP_K,
                List.of("fixed"), List.of("allowed-*"), List.of("blocked"),
                0, SkillFilterOptions.defaults());

        assertThat(policy.permissionRules())
                .extracting(rule -> rule.action() + ":" + rule.resource() + ":" + rule.effect())
                .containsExactly("skill:*:DENY", "skill:allowed-*:ALLOW", "skill:blocked:DENY");
    }
}
