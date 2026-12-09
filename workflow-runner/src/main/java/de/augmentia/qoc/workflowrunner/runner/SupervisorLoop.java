package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.oc.engine.core.port.runtime.Supervisor;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Executes a supervisor plan step by step.
 *
 * <p>The supervisor only decides; this loop invokes the chosen agent through
 * the supplied function (a QOC subagent session in the workflow) and feeds the
 * result back as state. It terminates on a supervisor decision, on the step
 * budget, or when the same agent produces the same output twice in a row
 * (fingerprint guard against loops).</p>
 */
public final class SupervisorLoop {

    public record Outcome(String output, List<String> steps, boolean finished, String stopReason) {
        public Outcome {
            if (output == null) output = "";
            steps = steps == null ? List.of() : List.copyOf(steps);
            if (stopReason == null) stopReason = "";
        }
    }

    private SupervisorLoop() {
    }

    public static Outcome run(Supervisor supervisor, Supervisor.Plan plan, int maxSteps,
                              Function<String, String> invoker) {
        if (supervisor == null) throw new IllegalArgumentException("supervisor must not be null");
        if (plan == null) throw new IllegalArgumentException("plan must not be null");
        if (invoker == null) throw new IllegalArgumentException("invoker must not be null");
        int budget = Math.max(1, maxSteps);
        Supervisor.State state = Supervisor.State.initial();
        List<String> steps = new ArrayList<>();
        String lastOutput = "";
        for (int iteration = 0; iteration < budget; iteration++) {
            Supervisor.Decision decision = supervisor.next(plan, state);
            if (decision == null || decision.finished()) {
                return new Outcome(decision == null ? lastOutput : decision.instruction(),
                        steps, true, "supervisor-finished");
            }
            String output = invoker.apply(decision.agent());
            String normalized = output == null ? "" : output;
            steps.add(decision.agent());
            boolean repeated = steps.size() >= 2
                    && steps.get(steps.size() - 1).equals(steps.get(steps.size() - 2))
                    && normalized.equals(lastOutput);
            lastOutput = normalized;
            if (repeated) {
                return new Outcome(lastOutput, steps, false, "fingerprint");
            }
            state = new Supervisor.State(steps, lastOutput);
        }
        return new Outcome(lastOutput, steps, false, "budget");
    }
}
