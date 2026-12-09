package de.augmentia.oc.engine.adapter.langchain4j.patterns;

import de.augmentia.oc.engine.core.port.runtime.AgenticPattern;

import dev.langchain4j.agentic.patterns.voting.VotingStrategy;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class LangChain4jVotingPatternTest {

    @Test
    void invokesEveryAgentAndAggregatesTheMajority() {
        LangChain4jVotingPattern pattern = new LangChain4jVotingPattern(VotingStrategy.majority());
        List<String> invoked = new ArrayList<>();
        AgenticPattern.Agent invoker = (agent, input) -> {
            invoked.add(agent + ":" + input);
            return "a".equals(agent) ? "yes" : "no";
        };

        AgenticPattern.Result result = pattern.run(new AgenticPattern.Request(
                "yes", List.of("a", "b", "c"), invoker));

        assertThat(invoked).containsExactly("a:yes", "b:yes", "c:yes");
        assertThat(result.agentOutputs()).containsOnlyKeys("a", "b", "c");
        assertThat(result.output()).isEqualTo("no");
    }

    @Test
    void highestStrategyPicksTheMaximumValue() {
        LangChain4jVotingPattern pattern = new LangChain4jVotingPattern(VotingStrategy.highest());

        AgenticPattern.Result result = pattern.run(new AgenticPattern.Request(
                "q", List.of("a", "b"),
                (agent, input) -> "a".equals(agent) ? "3" : "7"));

        assertThat(result.output()).isEqualTo("7");
    }

    @Test
    void descriptorIsStable() {
        AgenticPattern.Descriptor descriptor = new LangChain4jVotingPattern().descriptor();

        assertThat(descriptor.name()).isEqualTo(LangChain4jVotingPattern.NAME);
        assertThat(descriptor.inputs()).containsExactly("input");
    }

    @Test
    void emptyAgentListYieldsEmptyOutput() {
        AgenticPattern.Result result = new LangChain4jVotingPattern().run(
                new AgenticPattern.Request("q", List.of(), (agent, input) -> "x"));

        assertThat(result.output()).isEmpty();
        assertThat(result.agentOutputs()).isEqualTo(Map.of());
    }
}
