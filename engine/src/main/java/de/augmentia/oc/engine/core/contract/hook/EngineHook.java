package de.augmentia.oc.engine.core.contract.hook;

/**
 * Lifecycle hook at the agent and model boundary.
 *
 * <p>Hooks are observational or transformative. They must not perform side
 * effects that belong to the execution core (journal append, claim release,
 * permission decision). Those invariants stay in {@code Step} and
 * {@code ToolRuntime}.</p>
 */
public interface EngineHook {

    default String name() {
        return getClass().getSimpleName();
    }

    default int order() {
        return 0;
    }

    default HookResult beforeAgent(HookContexts.BeforeAgent context) {
        return HookResult.continueResult();
    }

    default HookResult afterAgent(HookContexts.AfterAgent context) {
        return HookResult.continueResult();
    }

    default HookResult beforeModelCall(HookContexts.BeforeModelCall context) {
        return HookResult.continueResult();
    }

    default HookResult afterModelCall(HookContexts.AfterModelCall context) {
        return HookResult.continueResult();
    }
}
