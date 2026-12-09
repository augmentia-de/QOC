package de.augmentia.oc.engine.core.port.runtime;

import java.util.List;

/**
 * Optional supervisor: picks the next agent for a plan step by step.
 *
 * <p>The supervisor only decides; execution happens as QOC subagent sessions
 * and the plan state lives in the journal. Implementations must be
 * deterministic given the same state and must terminate (a decision is either
 * a known agent or {@code finished}).</p>
 */
public interface Supervisor {

    Decision next(Plan plan, State state);

    record Plan(String goal, List<String> agents) {
        public Plan {
            if (goal == null) goal = "";
            agents = agents == null ? List.of() : List.copyOf(agents);
        }
    }

    record State(List<String> completedSteps, String lastOutput) {
        public State {
            completedSteps = completedSteps == null ? List.of() : List.copyOf(completedSteps);
            if (lastOutput == null) lastOutput = "";
        }

        public static State initial() {
            return new State(List.of(), "");
        }
    }

    record Decision(String agent, String instruction, boolean finished) {
        public Decision {
            if (agent == null) agent = "";
            if (instruction == null) instruction = "";
        }

        public static Decision done(String summary) {
            return new Decision("", summary == null ? "" : summary, true);
        }

        public static Decision delegate(String agent, String instruction) {
            return new Decision(agent, instruction, false);
        }
    }
}
