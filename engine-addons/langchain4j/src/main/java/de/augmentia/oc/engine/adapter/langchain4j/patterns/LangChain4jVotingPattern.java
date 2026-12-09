package de.augmentia.oc.engine.adapter.langchain4j.patterns;

import de.augmentia.oc.engine.core.port.runtime.AgenticPattern;

import dev.langchain4j.agentic.patterns.voting.VotingStrategy;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Voting pattern over QOC agents, using LangChain4j's {@link VotingStrategy}
 * for the aggregation (majority, average, highest).
 *
 * <p>Every listed agent is invoked once with the same input; the strategy
 * aggregates their answers. The per-agent answers are returned for the
 * journal/UI, but the aggregate is the only authoritative output.</p>
 */
public final class LangChain4jVotingPattern implements AgenticPattern {

    public static final String NAME = "voting";

    private final VotingStrategy strategy;

    public LangChain4jVotingPattern() {
        this(VotingStrategy.majority());
    }

    public LangChain4jVotingPattern(VotingStrategy strategy) {
        this.strategy = strategy == null ? VotingStrategy.majority() : strategy;
    }

    @Override
    public Descriptor descriptor() {
        return new Descriptor(NAME, "Several agents vote on the same input; the votes are aggregated.",
                List.of("input"), List.of("output"));
    }

    @Override
    public Result run(Request request) {
        if (request == null) throw new IllegalArgumentException("request must not be null");
        Map<String, String> agentOutputs = new LinkedHashMap<>();
        for (String agent : request.agents()) {
            agentOutputs.put(agent, request.invoker().invoke(agent, request.input()));
        }
        Object aggregate = strategy.aggregate(new java.util.ArrayList<Object>(agentOutputs.values()));
        return new Result(aggregate == null ? "" : String.valueOf(aggregate), agentOutputs);
    }
}
