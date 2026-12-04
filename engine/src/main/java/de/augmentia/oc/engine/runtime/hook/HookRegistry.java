package de.augmentia.oc.engine.runtime.hook;

import de.augmentia.oc.engine.core.contract.hook.EngineHook;
import de.augmentia.oc.engine.core.contract.hook.HookContexts;
import de.augmentia.oc.engine.core.contract.hook.HookResult;
import de.augmentia.oc.engine.core.contract.provider.ModelEvent;
import de.augmentia.oc.engine.core.contract.provider.ModelRequest;
import de.augmentia.oc.engine.core.model.Option;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Ordered, thread-safe registry for {@link EngineHook}s. Hooks are applied to
 * immutable snapshots; a hook that throws is isolated by default and logged.
 */
public final class HookRegistry {

    public enum FailurePolicy {
        ISOLATE,
        CHAIN_ABORT
    }

    private static final Logger LOG = Logger.getLogger(HookRegistry.class.getName());

    private final List<EngineHook> hooks;
    private final FailurePolicy failurePolicy;

    public HookRegistry(List<EngineHook> hooks) {
        this(hooks, FailurePolicy.ISOLATE);
    }

    public HookRegistry(List<EngineHook> hooks, FailurePolicy failurePolicy) {
        this.hooks = hooks == null ? List.of() : hooks.stream()
                .filter(java.util.Objects::nonNull)
                .sorted(Comparator.comparingInt(EngineHook::order))
                .toList();
        this.failurePolicy = failurePolicy == null ? FailurePolicy.ISOLATE : failurePolicy;
    }

    public static HookRegistry empty() {
        return new HookRegistry(List.of());
    }

    public List<EngineHook> hooks() {
        return hooks;
    }

    public BeforeModelOutcome beforeModelCall(HookContexts.BeforeModelCall context) {
        ModelRequest current = context.request();
        for (EngineHook hook : hooks) {
            final ModelRequest input = current;
            HookResult result = invoke(() -> hook.beforeModelCall(
                    new HookContexts.BeforeModelCall(context.sessionId(), context.agentId(), input)), hook);
            if (result instanceof HookResult.Reject reject) {
                return new BeforeModelOutcome(current, Option.some(reject.reason()));
            }
            if (result instanceof HookResult.Replace<?> replace && replace.value() instanceof ModelRequest request) {
                current = request;
            }
        }
        return new BeforeModelOutcome(current, Option.none());
    }

    public AfterModelOutcome afterModelCall(HookContexts.AfterModelCall context) {
        List<ModelEvent> current = context.events();
        for (EngineHook hook : hooks) {
            final List<ModelEvent> input = current;
            HookResult result = invoke(() -> hook.afterModelCall(
                    new HookContexts.AfterModelCall(context.sessionId(), context.agentId(), context.request(), input)), hook);
            if (result instanceof HookResult.Reject reject) {
                return new AfterModelOutcome(current, Option.some(reject.reason()));
            }
            if (result instanceof HookResult.Replace<?> replace
                    && replace.value() instanceof List<?> list
                    && list.stream().allMatch(ModelEvent.class::isInstance)) {
                @SuppressWarnings("unchecked")
                List<ModelEvent> events = (List<ModelEvent>) list;
                current = List.copyOf(events);
            }
        }
        return new AfterModelOutcome(current, Option.none());
    }

    private HookResult invoke(java.util.function.Supplier<HookResult> supplier, EngineHook hook) {
        try {
            HookResult result = supplier.get();
            return result == null ? HookResult.continueResult() : result;
        } catch (RuntimeException e) {
            LOG.log(Level.WARNING, "hook '" + hook.name() + "' failed", e);
            if (failurePolicy == FailurePolicy.CHAIN_ABORT) throw e;
            return HookResult.continueResult();
        }
    }

    public record BeforeModelOutcome(ModelRequest request, Option<String> rejection) {
        public BeforeModelOutcome {
            if (request == null) throw new IllegalArgumentException("request must not be null");
            if (rejection == null) rejection = Option.none();
        }
    }

    public record AfterModelOutcome(List<ModelEvent> events, Option<String> rejection) {
        public AfterModelOutcome {
            events = events == null ? List.of() : List.copyOf(events);
            if (rejection == null) rejection = Option.none();
        }
    }
}
