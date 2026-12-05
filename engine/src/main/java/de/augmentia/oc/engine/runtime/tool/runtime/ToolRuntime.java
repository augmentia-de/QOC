package de.augmentia.oc.engine.runtime.tool.runtime;

import de.augmentia.oc.engine.core.contract.permission.DataPolicy;
import de.augmentia.oc.engine.core.contract.permission.DataPolicyDecision;
import de.augmentia.oc.engine.core.contract.permission.DataPolicyEffect;
import de.augmentia.oc.engine.core.contract.permission.PermissionGate;
import de.augmentia.oc.engine.core.contract.permission.PermissionRequest;
import de.augmentia.oc.engine.core.contract.tool.Hooks;
import de.augmentia.oc.engine.core.contract.tool.ToolCall;
import de.augmentia.oc.engine.core.contract.tool.ToolContext;
import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.core.contract.tool.ToolFailure;
import de.augmentia.oc.engine.core.contract.permission.PermissionDenied;
import de.augmentia.oc.engine.core.contract.tool.ToolOutcome;
import de.augmentia.oc.engine.core.contract.tool.ToolResult;
import de.augmentia.oc.engine.core.contract.tool.ToolSnapshot;
import de.augmentia.oc.engine.runtime.tool.fs.ReadTool;
import de.augmentia.oc.engine.core.eval.OutputBounding;
import de.augmentia.oc.engine.core.json.Json;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.json.Result;
import de.augmentia.oc.engine.core.model.SessionError;
import de.augmentia.oc.engine.core.model.ToolContent;
import de.augmentia.oc.engine.core.port.store.ToolOutputStore;
import de.augmentia.oc.engine.core.port.store.ToolResultCache;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

/**
 * The tool execution chain: pre-hook, snapshot resolution, input decode,
 * permission, execution, output decode, post-hook, normalization, bounding.
 */
public final class ToolRuntime {
    private static final Logger LOG = Logger.getLogger(ToolRuntime.class.getName());
    private static final java.util.concurrent.ExecutorService TIMEOUT_EXECUTOR =
            java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor();

    private final ToolSnapshot snapshot;
    private final ToolAuthorizer authorizer;
    private final PermissionGate permission;
    private final Hooks hooks;
    private final ToolOutputStore outputStore;
    private final ToolResultCache resultCache;
    private final long stepTimeoutSeconds;
    private final long cacheTtlSeconds;
    private DataPolicy dataPolicy; // optional, null = pass-through

    public ToolRuntime(ToolSnapshot snapshot, ToolAuthorizer authorizer, PermissionGate permission,
                       Hooks hooks, ToolOutputStore outputStore) {
        this(snapshot, authorizer, permission, hooks, outputStore, null);
    }

    public ToolRuntime(ToolSnapshot snapshot, ToolAuthorizer authorizer, PermissionGate permission,
                       Hooks hooks, ToolOutputStore outputStore, ToolResultCache resultCache) {
        this(snapshot, authorizer, permission, hooks, outputStore, resultCache, 30);
    }

    public ToolRuntime(ToolSnapshot snapshot, ToolAuthorizer authorizer, PermissionGate permission,
                       Hooks hooks, ToolOutputStore outputStore, ToolResultCache resultCache,
                       long stepTimeoutSeconds) {
        this(snapshot, authorizer, permission, hooks, outputStore, resultCache, stepTimeoutSeconds, 0);
    }

    public ToolRuntime(ToolSnapshot snapshot, ToolAuthorizer authorizer, PermissionGate permission,
                       Hooks hooks, ToolOutputStore outputStore, ToolResultCache resultCache,
                       long stepTimeoutSeconds, long cacheTtlSeconds) {
        if (snapshot == null || authorizer == null || permission == null || hooks == null
                || outputStore == null) {
            throw new IllegalArgumentException("runtime dependencies must not be null");
        }
        this.snapshot = snapshot;
        this.authorizer = authorizer;
        this.permission = permission;
        this.hooks = hooks;
        this.outputStore = outputStore;
        this.resultCache = resultCache;
        this.stepTimeoutSeconds = stepTimeoutSeconds > 0 ? stepTimeoutSeconds : 30;
        this.cacheTtlSeconds = cacheTtlSeconds > 0 ? cacheTtlSeconds : 0;
    }

    /** Optional data-level policy. Null disables (pass-through). */
    public void setDataPolicy(DataPolicy policy) {
        this.dataPolicy = policy;
    }

    public DataPolicy dataPolicy() {
        return dataPolicy;
    }

    public ToolOutcome execute(ToolCall rawCall, ToolContext context) {
        if (rawCall == null || context == null) {
            throw new IllegalArgumentException("call and context must not be null");
        }
        try {
            ToolCall call = hooks.beforeToolCall(context, rawCall);
            if (call == null) throw new ToolFailure("pre-hook returned no call");

            LOG.fine("tool execute: " + call.name());
            ToolDefinition definition = snapshot.require(call.name());
            JsonValue decodedInput = decode(call.input(), definition.inputSchema(), "input");

            PermissionRequest request = authorizer.request(context, definition, call);
            permission.assertAllowed(request);

            // Idempotency: return the cached result only after the current
            // permission decision allowed this call. A replay must not bypass a
            // policy change that now denies the tool.
            if (resultCache != null && context.idempotencyKey() != null) {
                java.time.Instant cutoff = cacheTtlSeconds > 0
                        ? java.time.Instant.now().minusSeconds(cacheTtlSeconds) : null;
                java.util.Optional<JsonValue> cached = resultCache.find(context.idempotencyKey(), cutoff);
                if (cached.isPresent()) {
                    ToolOutcome decoded = ToolOutcomeJson.decode(cached.get());
                    if (decoded != null) {
                        LOG.fine("tool cache hit: " + call.name());
                        return decoded;
                    }
                }
            }

            ToolOutcome outcome;
            boolean longRunning = call.name().value().equals("subagent")
                || call.name().value().equals("task")
                || call.name().value().equals("question");
            if (stepTimeoutSeconds > 0 && !longRunning) {
                java.util.concurrent.Future<ToolOutcome> future = TIMEOUT_EXECUTOR.submit(() ->
                        definition.execute().execute(decodedInput, context));
                try {
                    outcome = future.get(stepTimeoutSeconds, java.util.concurrent.TimeUnit.SECONDS);
                } catch (java.util.concurrent.TimeoutException te) {
                    future.cancel(true);
                    outcome = ReadTool.failure(call.name().value(), "step timeout after " + stepTimeoutSeconds + "s");
                } catch (java.util.concurrent.ExecutionException e) {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    if (cause instanceof de.augmentia.oc.engine.core.error.Defect) {
                        throw (de.augmentia.oc.engine.core.error.Defect) cause;
                    }
                    if (cause instanceof de.augmentia.oc.engine.core.contract.tool.ToolFailure tf) {
                        outcome = ReadTool.failure(call.name().value(), tf.getMessage());
                    } else {
                        outcome = ReadTool.failure(call.name().value(), "tool error: " + cause.getMessage());
                    }
                } catch (Exception e) {
                    if (e instanceof de.augmentia.oc.engine.core.error.Defect) {
                        throw (de.augmentia.oc.engine.core.error.Defect) e;
                    }
                    outcome = ReadTool.failure(call.name().value(), "tool error: " + e.getMessage());
                }
            } else {
                outcome = definition.execute().execute(decodedInput, context);
            }
            LOG.fine("tool outcome: " + call.name() + " -> " + outcome.getClass().getSimpleName());
            if (outcome instanceof ToolOutcome.Failed failed) {
                return keyed(failed, context);
            }
            if (!(outcome instanceof ToolOutcome.Ok ok)) {
                // Empty/InvalidArgument/Unavailable carry no ToolResult; pass
                // them through unchanged.
                return outcome;
            }
            ToolResult result = keyed(ok.result(), context);

            if (definition.outputSchema().isPresent()) {
                JsonValue output = result.output().orElse(JsonValue.ofNull());
                decode(output, definition.outputSchema().orElseThrow(), "output");
            }

            ToolResult hooked;
            try {
                hooked = hooks.afterToolCall(context, result);
            } catch (RuntimeException hookFailure) {
                // Post-hooks are observability/redaction aids: a broken hook
                // must not turn a successful tool call into a failure.
                LOG.warning("afterToolCall hook failed for " + call.name() + ": "
                        + hookFailure.getMessage());
                hooked = result;
            }
            ToolResult normalized = normalize(hooked);

            // Optional data-level policy (allow/filter/deny).
            if (dataPolicy != null) {
                DataPolicyDecision decision = dataPolicy.evaluate(context.sessionId(),
                        context.agentId().value(),
                        call.name().value(), call.name().value(), normalized.output().orElse(null));
                if (decision.effect() == DataPolicyEffect.DENY) {
                    ToolOutcome.Failed fo = keyed(new ToolOutcome.Failed(
                            new SessionError.ToolExecutionError("data_policy_denied", decision.reason())), context);
                    if (resultCache != null && context.idempotencyKey() != null) {
                        try { resultCache.store(context.idempotencyKey(), context.sessionId().value(),
                                call.name().value(), ToolOutcomeJson.encode(fo)); } catch (RuntimeException ignored) {}
                    }
                    return fo;
                }
                if (decision.effect() == DataPolicyEffect.FILTER && decision.filteredOutput() != null) {
                    // Replace the tool result output with the filtered version.
                    normalized = new ToolResult(de.augmentia.oc.engine.core.model.Option.some(decision.filteredOutput()),
                            normalized.content(), normalized.metadata());
                }
            }

            ToolOutcome.Ok finalOutcome = new ToolOutcome.Ok(bound(normalized, call, context));
            if (resultCache != null && context.idempotencyKey() != null) {
                try { resultCache.store(context.idempotencyKey(), context.sessionId().value(),
                        call.name().value(), ToolOutcomeJson.encode(finalOutcome)); } catch (RuntimeException ignored) {}
            }
            return finalOutcome;
        } catch (PermissionDenied denied) {
            ToolOutcome.Failed fo = keyed(new ToolOutcome.Failed(new SessionError.ToolExecutionError("permission_denied",
                    denied.getMessage())), context);
            if (resultCache != null && context.idempotencyKey() != null) {
                try { resultCache.store(context.idempotencyKey(), context.sessionId().value(),
                        rawCall.name().value(), ToolOutcomeJson.encode(fo)); } catch (RuntimeException ignored) {}
            }
            return fo;
        } catch (de.augmentia.oc.engine.core.error.PausedException paused) {
            return new ToolOutcome.Paused(paused.approvalId(), paused.approvalUrl());
        } catch (ToolFailure failure) {
            ToolOutcome.Failed fo = keyed(new ToolOutcome.Failed(new SessionError.ToolExecutionError("tool_failure",
                    failure.getMessage())), context);
            if (resultCache != null && context.idempotencyKey() != null) {
                try { resultCache.store(context.idempotencyKey(), context.sessionId().value(),
                        rawCall.name().value(), ToolOutcomeJson.encode(fo)); } catch (RuntimeException ignored) {}
            }
            return fo;
        }
    }

    private JsonValue decode(JsonValue value, de.augmentia.oc.engine.core.json.Schema schema, String what) {
        Result<JsonValue> decoded = Json.decode(value, schema);
        if (decoded instanceof Result.Err<JsonValue> error) {
            throw new ToolFailure("Invalid JSON/parameter (" + what + ") for "
                    + error.error().path() + ": " + error.error().message()
                    + ". Please provide valid JSON according to the tool schema and try again.");
        }
        return decoded.valueOrNull();
    }

    private static ToolResult keyed(ToolResult result, ToolContext context) {
        Map<String, Object> metadata = new java.util.LinkedHashMap<>(result.metadata());
        metadata.put("idempotencyKey", context.idempotencyKey().value());
        return new ToolResult(result.output(), result.content(), metadata);
    }

    private static ToolOutcome.Failed keyed(ToolOutcome.Failed failed, ToolContext context) {
        Map<String, Object> metadata = new java.util.LinkedHashMap<>(failed.metadata());
        metadata.put("idempotencyKey", context.idempotencyKey().value());
        return new ToolOutcome.Failed(failed.error(), metadata);
    }

    private static ToolResult normalize(ToolResult result) {
        if (!result.content().isEmpty()) return result;
        if (result.output().isEmpty()) return result;
        JsonValue output = result.output().orElseThrow();
        String text = output instanceof JsonValue.Str str ? str.value() : Json.encode(output);
        return new ToolResult(result.output(), List.of(new ToolContent.TextItem(text)), result.metadata());
    }

    private ToolResult bound(ToolResult result, ToolCall call, ToolContext context) {
        OutputBounding.Result bounded = OutputBounding.boundStoring(result,
                fullText -> outputStore.save(context.sessionId(), call.id().value(),
                        fullText.getBytes(StandardCharsets.UTF_8)));
        if (bounded instanceof OutputBounding.Result.Truncated truncated) {
            return truncated.result();
        }
        return result;
    }
}
