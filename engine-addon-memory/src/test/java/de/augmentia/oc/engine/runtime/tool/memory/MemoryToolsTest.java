package de.augmentia.oc.engine.runtime.tool.memory;

import de.augmentia.oc.engine.adapter.memory.InMemoryMemoryStore;
import de.augmentia.oc.engine.core.contract.permission.PermissionGate;
import de.augmentia.oc.engine.core.contract.permission.PermissionRequest;
import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.core.contract.tool.ToolOutcome;
import de.augmentia.oc.engine.core.json.Json;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.json.Result;
import de.augmentia.oc.engine.core.contract.tool.ToolContext;
import de.augmentia.oc.engine.core.model.Fact;
import de.augmentia.oc.engine.core.model.MemoryScope;
import de.augmentia.oc.engine.core.model.Effect;
import de.augmentia.oc.engine.core.model.Rule;
import de.augmentia.oc.engine.core.port.store.MemoryStore;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class MemoryToolsTest {

    @Test
    void memoryWriteStoresFact() {
        MemoryStore store = new InMemoryMemoryStore();
        ToolDefinition def = MemoryWriteTool.definition(store, null);
        JsonValue input = JsonValue.of(java.util.Map.of(
                "entity", JsonValue.of("Quarkus"),
                "relation", JsonValue.of("version"),
                "value", JsonValue.of("3.40")));
        ToolOutcome outcome = def.execute().execute(input, new ToolContext(de.augmentia.oc.engine.core.model.SessionId.create(), de.augmentia.oc.engine.core.model.AgentId.create(), de.augmentia.oc.engine.core.model.MessageId.create(), de.augmentia.oc.engine.core.model.CallId.create()));
        assertInstanceOf(ToolOutcome.Ok.class, outcome);
        assertFalse(store.query(new de.augmentia.oc.engine.core.model.MemoryQuery("Quarkus", null, null, null, 10)).isEmpty());
    }

    @Test
    void memoryQueryReturnsFacts() {
        MemoryStore store = new InMemoryMemoryStore();
        store.upsert(new de.augmentia.oc.engine.core.model.Fact("f1", "Quarkus", "version", "3.40",
                java.time.Instant.now(), null, null, java.util.List.of(), 1.0, 0));
        ToolDefinition def = MemoryQueryTool.definition(store, null);
        JsonValue input = JsonValue.of(java.util.Map.of("entity", JsonValue.of("Quarkus")));
        ToolOutcome outcome = def.execute().execute(input, new ToolContext(de.augmentia.oc.engine.core.model.SessionId.create(), de.augmentia.oc.engine.core.model.AgentId.create(), de.augmentia.oc.engine.core.model.MessageId.create(), de.augmentia.oc.engine.core.model.CallId.create()));
        assertInstanceOf(ToolOutcome.Ok.class, outcome);
    }

    @Test
    void memoryWriteStoresProvenanceConfidenceAndTier() {
        MemoryStore store = new InMemoryMemoryStore();
        ToolDefinition def = MemoryWriteTool.definition(store, null);
        JsonValue input = JsonValue.of(Map.of(
                "entity", JsonValue.of("Quarkus"),
                "relation", JsonValue.of("version"),
                "value", JsonValue.of("3.40"),
                "provenance", JsonValue.of(List.of(
                        JsonValue.of("file:pom.xml#L21"),
                        JsonValue.of("session:ses_1"))),
                "confidence", JsonValue.of(0.42),
                "tier", JsonValue.of(2),
                "tags", JsonValue.of(List.of(JsonValue.of("java"), JsonValue.of("build")))));

        ToolOutcome outcome = execute(def, input);

        assertInstanceOf(ToolOutcome.Ok.class, outcome);
        Fact stored = store.query(new de.augmentia.oc.engine.core.model.MemoryQuery(
                "Quarkus", "version", null, null, 10)).get(0);
        assertTrue(stored.provenance().contains("file:pom.xml#L21"));
        assertTrue(stored.provenance().contains("session:ses_1"));
        assertTrue(stored.provenance().stream().anyMatch(source ->
                source.startsWith("session:ses_") && !source.equals("session:ses_1")));
        assertEquals(0.42, stored.confidence());
        assertEquals(2, stored.tier());
        assertEquals(List.of("java", "build"), stored.tags());
    }

    @Test
    void memoryQueryHidesRetiredFactsByDefaultAndCanIncludeThem() {
        MemoryStore store = new InMemoryMemoryStore();
        store.upsert(new Fact("current", "Quarkus", "state_current", "3.40",
                Instant.now(), Instant.now(), null, List.of(), 1.0, 0));
        store.upsert(new Fact("old", "Quarkus", "state_old", "3.39",
                Instant.now(), Instant.now(), null, List.of(), 1.0, 0));
        store.retire("old", "superseded", "current");
        ToolDefinition def = MemoryQueryTool.definition(store, null);

        String active = text(execute(def, JsonValue.of(Map.of("text", JsonValue.of("Quarkus")))));
        String history = text(execute(def, JsonValue.of(Map.of(
                "text", JsonValue.of("Quarkus"),
                "includeRetired", JsonValue.of(true)))));

        assertFalse(active.contains("[old]"));
        assertTrue(active.contains("[current]"));
        assertTrue(history.contains("[old]"));
    }

    @Test
    void memoryToolsInvokePermissionGate() {
        MemoryStore store = new InMemoryMemoryStore();
        AtomicInteger checks = new AtomicInteger();
        PermissionGate gate = new PermissionGate() {
            @Override
            public void assertAllowed(PermissionRequest request) {
                checks.incrementAndGet();
            }
        };
        ToolDefinition write = MemoryWriteTool.definition(store, gate);
        ToolDefinition query = MemoryQueryTool.definition(store, gate);

        execute(write, JsonValue.of(Map.of(
                "entity", JsonValue.of("Quarkus"),
                "relation", JsonValue.of("version"),
                "value", JsonValue.of("3.40"))));
        execute(query, JsonValue.of(Map.of("entity", JsonValue.of("Quarkus"))));

        assertEquals(2, checks.get());
    }

    @Test
    void memoryWriteSchemaAcceptsProvenanceAsStringOrArray() {
        ToolDefinition def = MemoryWriteTool.definition(new InMemoryMemoryStore(), null);
        String base = "{\"entity\":\"Quarkus\",\"relation\":\"version\",\"value\":\"3.40\"";

        assertInstanceOf(Result.Ok.class, Json.decode(
                base + ",\"provenance\":\"file:pom.xml\"}", def.inputSchema()));
        assertInstanceOf(Result.Ok.class, Json.decode(
                base + ",\"provenance\":[\"file:pom.xml\"]}", def.inputSchema()));
        assertInstanceOf(Result.Err.class, Json.decode(
                base + ",\"provenance\":42}", def.inputSchema()));
    }

    @Test
    void toolsUseTheScopeFromTheToolContext() {
        MemoryStore store = new InMemoryMemoryStore();
        MemoryScope alice = MemoryScope.project("qoc", "alice");
        MemoryScope bob = MemoryScope.project("qoc", "bob");
        ToolDefinition write = MemoryWriteTool.definition(store, null);
        ToolDefinition query = MemoryQueryTool.definition(store, null);
        JsonValue input = JsonValue.of(Map.of(
                "entity", JsonValue.of("Quarkus"),
                "relation", JsonValue.of("version"),
                "value", JsonValue.of("3.40")));

        execute(write, input, alice);
        String aliceResult = text(execute(query, JsonValue.of(Map.of("entity", JsonValue.of("Quarkus"))), alice));
        String bobResult = text(execute(query, JsonValue.of(Map.of("entity", JsonValue.of("Quarkus"))), bob));

        assertTrue(aliceResult.contains("3.40"));
        assertFalse(bobResult.contains("3.40"));
        assertEquals(alice, store.query(new de.augmentia.oc.engine.core.model.MemoryQuery(
                null, null, null, null, 10, alice, false)).get(0).scope());
    }

    @Test
    void usesSpecificReadWritePermissionsWhenConfigured() {
        MemoryStore store = new InMemoryMemoryStore();
        AtomicReference<String> action = new AtomicReference<>();
        PermissionGate gate = request -> action.set(request.action());
        ToolDefinition write = MemoryWriteTool.definition(store, gate);
        ToolDefinition query = MemoryQueryTool.definition(store, gate);
        List<Rule> writeRules = List.of(new Rule("memory.write", "memory", Effect.ALLOW));
        List<Rule> readRules = List.of(new Rule("memory.read", "memory", Effect.ALLOW));

        write.execute().execute(JsonValue.of(Map.of(
                "entity", JsonValue.of("Quarkus"),
                "relation", JsonValue.of("version"),
                "value", JsonValue.of("3.40"))), context(writeRules));

        assertEquals("memory.write", action.get());

        query.execute().execute(JsonValue.of(Map.of("entity", JsonValue.of("Quarkus"))),
                context(readRules));

        assertEquals("memory.read", action.get());
    }

    @Test
    void readOnlyAgentCannotWriteThroughThePermissionGate() {
        MemoryStore store = new InMemoryMemoryStore();
        List<Rule> rules = List.of(
                new Rule("memory", "memory", Effect.ALLOW),
                new Rule("memory.write", "memory", Effect.DENY),
                new Rule("memory.read", "memory", Effect.ALLOW));
        PermissionGate gate = request -> {
            Effect effect = de.augmentia.oc.engine.core.eval.PermissionRules.evaluate(
                    rules, request.action(), request.resources().getFirst());
            if (effect == Effect.DENY) {
                throw new de.augmentia.oc.engine.core.contract.permission.PermissionDenied(
                        request, "read-only memory agent");
            }
        };
        ToolDefinition write = MemoryWriteTool.definition(store, gate);
        ToolDefinition query = MemoryQueryTool.definition(store, gate);

        assertThrows(de.augmentia.oc.engine.core.contract.permission.PermissionDenied.class,
                () -> write.execute().execute(JsonValue.of(Map.of(
                        "entity", JsonValue.of("Quarkus"),
                        "relation", JsonValue.of("version"),
                        "value", JsonValue.of("3.40"))), context(rules)));
        assertTrue(text(query.execute().execute(JsonValue.of(Map.of(
                "entity", JsonValue.of("Quarkus"))), context(rules))).contains("Found 0 facts"));
    }

    @Test
    void memoryWriteRequiresEntity() {
        MemoryStore store = new InMemoryMemoryStore();
        ToolDefinition def = MemoryWriteTool.definition(store, null);
        JsonValue input = JsonValue.of(java.util.Map.of("relation", JsonValue.of("version"), "value", JsonValue.of("3.40")));
        assertThrows(Exception.class, () -> def.execute().execute(input, new ToolContext(de.augmentia.oc.engine.core.model.SessionId.create(), de.augmentia.oc.engine.core.model.AgentId.create(), de.augmentia.oc.engine.core.model.MessageId.create(), de.augmentia.oc.engine.core.model.CallId.create())));
    }
    private static ToolOutcome execute(ToolDefinition definition, JsonValue input) {
        return execute(definition, input, MemoryScope.global());
    }

    private static ToolOutcome execute(ToolDefinition definition, JsonValue input, MemoryScope scope) {
        return definition.execute().execute(input, context(scope, List.of()));
    }

    private static ToolContext context(List<Rule> rules) {
        return context(MemoryScope.global(), rules);
    }

    private static ToolContext context(MemoryScope scope, List<Rule> rules) {
        return new ToolContext(
                de.augmentia.oc.engine.core.model.SessionId.create(),
                de.augmentia.oc.engine.core.model.AgentId.create(),
                de.augmentia.oc.engine.core.model.MessageId.create(),
                de.augmentia.oc.engine.core.model.CallId.create(),
                null, de.augmentia.oc.engine.core.model.Principal.anonymous(),
                de.augmentia.oc.engine.core.port.world.ToolTokenService.disabled(),
                rules, scope);
    }

    private static String text(ToolOutcome outcome) {
        ToolOutcome.Ok ok = (ToolOutcome.Ok) outcome;
        StringBuilder result = new StringBuilder();
        for (var content : ok.result().content()) {
            if (content instanceof de.augmentia.oc.engine.core.model.ToolContent.TextItem text) {
                result.append(text.text());
            }
        }
        return result.toString();
    }
}
