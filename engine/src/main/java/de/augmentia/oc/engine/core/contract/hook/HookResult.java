package de.augmentia.oc.engine.core.contract.hook;

/**
 * Typed result of a lifecycle hook. Hooks never mutate the running context;
 * they return a replacement or a rejection.
 */
public sealed interface HookResult
        permits HookResult.Continue, HookResult.Replace, HookResult.Reject {

    record Continue() implements HookResult {
        public static final Continue INSTANCE = new Continue();
    }

    record Replace<T>(T value) implements HookResult {
        public Replace {
            if (value == null) throw new IllegalArgumentException("replacement must not be null");
        }
    }

    record Reject(String reason) implements HookResult {
        public Reject {
            if (reason == null || reason.isBlank()) reason = "rejected by hook";
        }
    }

    static HookResult continueResult() {
        return Continue.INSTANCE;
    }
}
