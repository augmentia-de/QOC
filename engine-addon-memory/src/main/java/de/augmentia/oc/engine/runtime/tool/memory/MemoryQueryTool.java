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

import java.util.List;
import java.util.Map;

/**
 * {@code memory_query}: queries the semantic memory.
 * Requires permission {@code memory}.
 */
public final class MemoryQueryTool {

    private static final int MAX_OUTPUT_CHARS = 6_000;

    private MemoryQueryTool() {
    }

    public static ToolDefinition definition(MemoryStore store, PermissionGate permissionGate) {
        if (store == null) throw new IllegalArgumentException("store must not be null");
        Schema input = Schema.obj(Map.of(
                "entity", Schema.opt(Schema.str()),
                "relation", Schema.opt(Schema.str()),
                "text", Schema.opt(Schema.str()),
                "limit", Schema.opt(Schema.intg()),
                "includeRetired", Schema.opt(Schema.bool()),
                "tags", Schema.opt(Schema.union(List.of(
                        Schema.str(), Schema.arr(Schema.str()))))));
        return new ToolDefinition(new ToolName("memory_query"),
                "Query semantic memory for facts. Retired facts are hidden by default; "
                        + "set includeRetired=true only for audit/history. Requires permission 'memory'.",
                input, Option.none(),
                (value, context) -> {
                    if (permissionGate != null) {
                        PermissionRequest req = new PermissionRequest(
                                de.augmentia.oc.engine.core.model.PermissionRequestId.create(),
                                context.sessionId(),
                                MemoryToolSupport.permissionAction(context, "memory.read"),
                                List.of("memory"),
                                List.of("memory"),
                                Map.of("tool", "memory_query"),
                                null, null);
                        permissionGate.assertAllowed(req);
                    }
                    String entity = MemoryToolSupport.optionalFilter(
                            JsonArgs.string(value, "entity"), "entity", MemoryToolSupport.MAX_ENTITY_LENGTH);
                    String relation = MemoryToolSupport.optionalFilter(
                            JsonArgs.string(value, "relation"), "relation", MemoryToolSupport.MAX_RELATION_LENGTH);
                    String text = MemoryToolSupport.optionalFilter(
                            JsonArgs.string(value, "text"), "text", MemoryToolSupport.MAX_TEXT_LENGTH);
                    int limit = MemoryToolSupport.limit(value, 20);
                    boolean includeRetired = MemoryToolSupport.includeRetired(value);
                    List<String> tags = MemoryToolSupport.tags(value);
                    List<Fact> facts = MemoryRetrievalService.retrieve(
                            store, entity, relation, text, limit, includeRetired,
                            context.memoryScope(), tags);
                    return new ToolOutcome.Ok(
                            de.augmentia.oc.engine.core.contract.tool.ToolResult.of(render(facts)));
                },
                new de.augmentia.oc.engine.core.contract.tool.ToolOptions(
                        Option.none(), Option.of("memory"), true, false));
    }

    private static String render(List<Fact> facts) {
        StringBuilder sb = new StringBuilder();
        sb.append("Found ").append(facts.size()).append(" facts:\n");
        for (Fact fact : facts) {
            String line = MemoryToolSupport.renderFact(fact);
            if (sb.length() + line.length() + 1 > MAX_OUTPUT_CHARS) {
                sb.append("- ... output truncated by memory_query\n");
                break;
            }
            sb.append(line).append('\n');
        }
        return sb.toString();
    }
}
