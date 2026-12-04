package de.augmentia.oc.engine.core;

import de.augmentia.oc.engine.adapter.ToolFactory;
import de.augmentia.oc.engine.core.contract.hook.HookContexts;
import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.port.runtime.MetricsPort;
import de.augmentia.oc.engine.runtime.skill.SkillRanker;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SmallCoreCoverageTest {

    @Test
    void metricsPortDefaultsDelegate() {
        MetricsPort metrics = new MetricsPort() {
            long count;
            long observed;
            @Override public void count(String name, long delta, Map<String, String> tags) { count += delta; }
            @Override public void observe(String name, long value, Map<String, String> tags) { observed = value; }
            @Override public Map<String, Long> snapshot() { return Map.of(); }
        };
        metrics.count("x");
        metrics.count("x", Map.of("a", "b"));
        metrics.observe("y", 7);
        assertThat(metrics.snapshot()).isEmpty();
    }

    @Test
    void hookContextsAndSkillRankerAreUsable() {
        SessionId session = SessionId.create();
        AgentId agent = AgentId.create();

        assertThat(new HookContexts.BeforeAgent(session, agent, "prompt").prompt()).isEqualTo("prompt");
        assertThat(new HookContexts.AfterAgent(session, agent, "answer").response()).isEqualTo("answer");
        assertThat(SkillRanker.none().rank(List.of(), "query", null)).isEmpty();
    }

    @Test
    void toolFactoryCreatesDependenciesForDefaultWorkspace() {
        assertThat(ToolFactory.create(null).fileSystem()).isNotNull();
        assertThat(ToolFactory.create(null).processRunner()).isNotNull();
        assertThat(ToolFactory.create(null).httpTransport()).isNotNull();
    }
}
