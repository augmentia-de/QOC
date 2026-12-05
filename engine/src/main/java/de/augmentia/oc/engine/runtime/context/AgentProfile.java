package de.augmentia.oc.engine.runtime.context;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.Effect;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.Rule;

import java.util.List;

/**
 * Minimal agent view needed to build a model request.
 *
 * <p>{@code maxSteps == 0} means no step limit. A positive value is the
 * maximum number of model rounds for one prompt.</p>
 *
 * <p>{@code temperature} and {@code topP} are request generation options.
 * Empty values mean "provider default" and are not sent.</p>
 */
public record AgentProfile(AgentId id, Option<String> system, int maxSteps, List<Rule> permissions,
                           boolean planMode, de.augmentia.oc.engine.core.contract.permission.AskMode askMode,
                           List<de.augmentia.oc.engine.core.eval.VerifyRule> verifyOnStop,
                           Option<Double> temperature, Option<Double> topP) {
    public AgentProfile {
        if (id == null) throw new IllegalArgumentException("id must not be null");
        if (system == null) system = Option.none();
        permissions = permissions == null ? List.of() : List.copyOf(permissions);
        if (askMode == null) askMode = de.augmentia.oc.engine.core.contract.permission.AskMode.INTERACTIVE;
        verifyOnStop = verifyOnStop == null ? List.of() : List.copyOf(verifyOnStop);
        if (temperature == null) temperature = Option.none();
        if (topP == null) topP = Option.none();
        if (maxSteps < 0) throw new IllegalArgumentException("maxSteps must not be negative; 0 means no limit");
        temperature.ifPresent(value -> {
            if (!Double.isFinite(value) || value < 0 || value > 2) {
                throw new IllegalArgumentException("temperature must be between 0 and 2");
            }
        });
        topP.ifPresent(value -> {
            if (!Double.isFinite(value) || value < 0 || value > 1) {
                throw new IllegalArgumentException("topP must be between 0 and 1");
            }
        });
    }

    /** Backwards-compatible profile without explicit generation options. */
    public AgentProfile(AgentId id, Option<String> system, int maxSteps, List<Rule> permissions,
                        boolean planMode, de.augmentia.oc.engine.core.contract.permission.AskMode askMode,
                        List<de.augmentia.oc.engine.core.eval.VerifyRule> verifyOnStop) {
        this(id, system, maxSteps, permissions, planMode, askMode, verifyOnStop, Option.none(), Option.none());
    }

    public AgentProfile(AgentId id, Option<String> system, int maxSteps, List<Rule> permissions) {
        this(id, system, maxSteps, permissions, false, null, List.of());
    }

    public AgentProfile(AgentId id, Option<String> system, int maxSteps, List<Rule> permissions,
                        boolean planMode, de.augmentia.oc.engine.core.contract.permission.AskMode askMode) {
        this(id, system, maxSteps, permissions, planMode, askMode, List.of());
    }

    /** Plan mode is detected from the agent name. */
    public static AgentProfile forAgent(AgentId id, Option<String> system, int maxSteps,
                                        List<Rule> permissions, String name) {
        return forAgent(id, system, maxSteps, permissions, name, null, List.of());
    }

    public static AgentProfile forAgent(AgentId id, Option<String> system, int maxSteps,
                                        List<Rule> permissions, String name,
                                        de.augmentia.oc.engine.core.contract.permission.AskMode askMode) {
        return forAgent(id, system, maxSteps, permissions, name, askMode, List.of());
    }

    public static AgentProfile forAgent(AgentId id, Option<String> system, int maxSteps,
                                        List<Rule> permissions, String name,
                                        de.augmentia.oc.engine.core.contract.permission.AskMode askMode,
                                        List<de.augmentia.oc.engine.core.eval.VerifyRule> verifyOnStop) {
        return forAgent(id, system, maxSteps, permissions, name, askMode, verifyOnStop,
                Option.none(), Option.none());
    }

    public static AgentProfile forAgent(AgentId id, Option<String> system, int maxSteps,
                                        List<Rule> permissions, String name,
                                        de.augmentia.oc.engine.core.contract.permission.AskMode askMode,
                                        List<de.augmentia.oc.engine.core.eval.VerifyRule> verifyOnStop,
                                        Option<Double> temperature, Option<Double> topP) {
        boolean plan = "plan".equalsIgnoreCase(name);
        // Auto-detect plan mode only for agents that deny edits entirely. An
        // agent with a global edit deny followed by scoped edit allows (for
        // example "edit * deny, edit docs/** allow") is not in plan mode.
        if (!plan && permissions != null) {
            boolean hasEditAllow = permissions.stream().anyMatch(r ->
                    "edit".equalsIgnoreCase(r.action()) && r.effect() == Effect.ALLOW);
            boolean hasGlobalEditDeny = permissions.stream().anyMatch(r ->
                    "edit".equalsIgnoreCase(r.action())
                            && ("*".equals(r.resource()) || "**".equals(r.resource()))
                            && r.effect() == Effect.DENY);
            plan = !hasEditAllow && hasGlobalEditDeny;
        }
        return new AgentProfile(id, system, maxSteps, permissions, plan, askMode, verifyOnStop,
                temperature, topP);
    }
}
