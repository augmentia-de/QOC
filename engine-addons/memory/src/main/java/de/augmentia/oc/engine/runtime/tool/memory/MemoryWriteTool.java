package de.augmentia.oc.engine.runtime.tool.memory;

import de.augmentia.oc.engine.core.contract.permission.PermissionGate;
import de.augmentia.oc.engine.core.contract.permission.PermissionRequest;
import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.core.contract.tool.ToolOutcome;
import de.augmentia.oc.engine.core.json.Schema;
import de.augmentia.oc.engine.core.model.Fact;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.ToolName;
import de.augmentia.oc.engine.core.port.store.MemoryStore;
import de.augmentia.oc.engine.runtime.tool.JsonArgs;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * {@code memory_write}: stores a fact in the semantic memory.
 * Requires permission {@code memory}.
 */
public final class MemoryWriteTool {

    private MemoryWriteTool() {
    }

    public static ToolDefinition definition(MemoryStore store, PermissionGate permissionGate) {
        if (store == null) throw new IllegalArgumentException("store must not be null");
        Schema input = Schema.obj(Map.of(
                "entity", Schema.str(),
                "relation", Schema.str(),
                "value", Schema.str(),
                "provenance", Schema.opt(Schema.union(List.of(
                        Schema.str(), Schema.arr(Schema.str())))),
                "confidence", Schema.opt(Schema.num()),
                "tier", Schema.opt(Schema.intg()),
                "tags", Schema.opt(Schema.union(List.of(
                        Schema.str(), Schema.arr(Schema.str()))))));
        return new ToolDefinition(new ToolName("memory_write"),
                "Store a fact in semantic memory. Optional provenance can be a string or string array; "
                        + "confidence (0..1) and tier (>=0) refine the fact. Requires permission 'memory'.",
                input, Option.none(),
                (value, context) -> {
                    if (permissionGate != null) {
                        PermissionRequest req = new PermissionRequest(
                                de.augmentia.oc.engine.core.model.PermissionRequestId.create(),
                                context.sessionId(),
                                MemoryToolSupport.permissionAction(context, "memory.write"),
                                List.of("memory"),
                                List.of("memory"),
                                Map.of("tool", "memory_write"),
                                null, null);
                        permissionGate.assertAllowed(req);
                    }
                    String entity = MemoryToolSupport.entity(JsonArgs.string(value, "entity"));
                    String relation = MemoryToolSupport.relation(JsonArgs.string(value, "relation"));
                    String factValue = MemoryToolSupport.value(JsonArgs.string(value, "value"));
                    List<String> provenance = new java.util.ArrayList<>(
                            MemoryToolSupport.provenance(value));
                    String sessionSource = "session:" + context.sessionId().value();
                    if (!provenance.contains(sessionSource)
                            && provenance.size() < MemoryToolSupport.MAX_PROVENANCE_ENTRIES) {
                        provenance.add(sessionSource);
                    }
                    double confidence = MemoryToolSupport.confidence(value);
                    int tier = MemoryToolSupport.tier(value);
                    List<String> tags = MemoryToolSupport.tags(value);
                    Instant now = Instant.now();
                    String factId = MemoryToolSupport.factId(entity, relation, factValue);
                    store.upsert(new Fact(factId, entity, relation, factValue, now, now, null,
                            provenance, confidence, tier, context.memoryScope(), tags));
                    return new ToolOutcome.Ok(
                            de.augmentia.oc.engine.core.contract.tool.ToolResult.of(
                                    "stored fact " + factId));
                },
                new de.augmentia.oc.engine.core.contract.tool.ToolOptions(
                        Option.none(), Option.of("memory"), true, false));
    }
}
