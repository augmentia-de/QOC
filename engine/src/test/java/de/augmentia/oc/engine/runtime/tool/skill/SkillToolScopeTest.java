package de.augmentia.oc.engine.runtime.tool.skill;

import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.core.contract.tool.ToolOptions;
import de.augmentia.oc.engine.core.contract.tool.ToolSnapshot;
import de.augmentia.oc.engine.core.json.Schema;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.ToolName;
import de.augmentia.oc.engine.runtime.tool.registry.ToolRegistry;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SkillToolScopeTest {

    private static ToolDefinition tool(String name) {
        return new ToolDefinition(new ToolName(name), "", Schema.obj(Map.of()), Option.none(),
                (input, context) -> null, ToolOptions.defaults());
    }

    @Test
    void activationAffectsOnlyTheNextSnapshot() {
        ToolRegistry registry = new ToolRegistry();
        ToolSnapshot frozen = registry.snapshot();
        SkillToolScope scope = new SkillToolScope();

        assertThat(scope.activate("s1", "skill-a", registry, List.of(tool("a_tool")))).isTrue();

        assertThat(frozen.definitions()).isEmpty();
        assertThat(registry.snapshot().definitions()).containsKey(new ToolName("a_tool"));
        assertThat(scope.activated("s1")).containsExactly("skill-a");
    }

    @Test
    void secondActivationIsANoOp() {
        ToolRegistry registry = new ToolRegistry();
        SkillToolScope scope = new SkillToolScope();
        scope.activate("s1", "skill-a", registry, List.of(tool("a_tool")));

        assertThat(scope.activate("s1", "skill-a", registry, List.of(tool("a_tool")))).isFalse();
        assertThat(scope.isActive("s1", "skill-a")).isTrue();
    }

    @Test
    void deactivationRemovesTheToolsFromTheRegistry() {
        ToolRegistry registry = new ToolRegistry();
        SkillToolScope scope = new SkillToolScope();
        scope.activate("s1", "skill-a", registry, List.of(tool("a_tool")));

        scope.deactivate("s1", "skill-a");

        assertThat(registry.snapshot().definitions()).doesNotContainKey(new ToolName("a_tool"));
        assertThat(scope.activated("s1")).isEmpty();
        assertThat(scope.isActive("s1", "skill-a")).isFalse();
    }

    @Test
    void sessionsAreIsolatedAndClearable() {
        ToolRegistry registry = new ToolRegistry();
        SkillToolScope scope = new SkillToolScope();
        scope.activate("s1", "skill-a", registry, List.of(tool("a_tool")));
        scope.activate("s2", "skill-b", registry, List.of(tool("b_tool")));

        assertThat(scope.activated("s2")).containsExactly("skill-b");

        scope.clear("s2");

        assertThat(scope.activated("s2")).isEmpty();
        assertThat(scope.activated("s1")).containsExactly("skill-a");
        assertThat(registry.snapshot().definitions()).containsKey(new ToolName("a_tool"))
                .doesNotContainKey(new ToolName("b_tool"));
    }

    @Test
    void validatesArguments() {
        SkillToolScope scope = new SkillToolScope();
        ToolRegistry registry = new ToolRegistry();

        assertThatThrownBy(() -> scope.activate(" ", "skill", registry, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> scope.activate("s1", " ", registry, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> scope.activate("s1", "skill", null, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
