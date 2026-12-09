package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.oc.engine.core.port.runtime.Supervisor;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class SupervisorLoopTest {

    private static final Supervisor.Plan PLAN = new Supervisor.Plan("goal", List.of("a", "b"));

    @Test
    void delegatesUntilTheSupervisorFinishes() {
        List<String> invoked = new ArrayList<>();
        Supervisor supervisor = (plan, state) -> state.completedSteps().size() < 2
                ? Supervisor.Decision.delegate(state.completedSteps().isEmpty() ? "a" : "b", "do it")
                : Supervisor.Decision.done("all good");

        SupervisorLoop.Outcome outcome = SupervisorLoop.run(supervisor, PLAN, 5, agent -> {
            invoked.add(agent);
            return "out-" + agent;
        });

        assertThat(invoked).containsExactly("a", "b");
        assertThat(outcome.finished()).isTrue();
        assertThat(outcome.stopReason()).isEqualTo("supervisor-finished");
        assertThat(outcome.output()).isEqualTo("all good");
        assertThat(outcome.steps()).containsExactly("a", "b");
    }

    @Test
    void budgetStopsTheLoop() {
        Supervisor supervisor = (plan, state) -> Supervisor.Decision.delegate("a", "again");

        SupervisorLoop.Outcome outcome = SupervisorLoop.run(supervisor, PLAN, 3,
                agent -> UUID.randomUUID().toString());

        assertThat(outcome.finished()).isFalse();
        assertThat(outcome.stopReason()).isEqualTo("budget");
        assertThat(outcome.steps()).hasSize(3);
    }

    @Test
    void fingerprintStopsRepeatedIdenticalSteps() {
        Supervisor supervisor = (plan, state) -> Supervisor.Decision.delegate("a", "again");

        SupervisorLoop.Outcome outcome = SupervisorLoop.run(supervisor, PLAN, 10, agent -> "same");

        assertThat(outcome.finished()).isFalse();
        assertThat(outcome.stopReason()).isEqualTo("fingerprint");
        assertThat(outcome.steps()).hasSize(2);
    }

    @Test
    void nullDecisionStopsSafely() {
        SupervisorLoop.Outcome outcome = SupervisorLoop.run((plan, state) -> null, PLAN, 3, agent -> "x");

        assertThat(outcome.finished()).isTrue();
        assertThat(outcome.steps()).isEmpty();
    }
}
