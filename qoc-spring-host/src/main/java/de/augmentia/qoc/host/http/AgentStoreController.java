package de.augmentia.qoc.host.http;

import de.augmentia.oc.engine.core.eval.PermissionRules;
import de.augmentia.oc.engine.core.model.Effect;
import de.augmentia.oc.engine.core.model.Rule;
import de.augmentia.oc.engine.http.AgentMarkdownExporter;
import de.augmentia.oc.engine.http.AgentMarkdownLoader;
import de.augmentia.oc.engine.http.Engine;
import de.augmentia.oc.engine.http.EngineConfig;
import de.augmentia.oc.engine.http.SessionAccessGuard;
import de.augmentia.oc.engine.runtime.context.ContextBuilder;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition.Agent;
import de.augmentia.qoc.workflowrunner.store.AgentStorePort;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Native port of the Quarkus {@code AgentStoreResource}: the global agent
 * store with create/update/rename/delete and the permission pre-check.
 */
@RestController
@RequestMapping("/api/agents")
public class AgentStoreController {

    private static final Pattern ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]*");

    private final AgentStorePort store;
    private final SessionAccessGuard accessGuard;
    private final ObjectProvider<Engine> engine;
    private final boolean adminOnlyStore;

    public AgentStoreController(AgentStorePort store, SessionAccessGuard accessGuard,
            ObjectProvider<Engine> engine,
            @Value("${engine.agents.store.admin-only:true}") boolean adminOnlyStore) {
        this.store = store;
        this.accessGuard = accessGuard;
        this.engine = engine;
        this.adminOnlyStore = adminOnlyStore;
    }

    @GetMapping
    public Map<String, Object> list() {
        String user = accessGuard == null ? null : accessGuard.currentUser();
        boolean admin = accessGuard != null && accessGuard.isAdmin();
        return Map.of("agents", store.listAll(user, admin));
    }

    @GetMapping("/{id}")
    public ResponseEntity<Object> get(@PathVariable String id) {
        if (!valid(id)) return badRequest("invalid agent id");
        Agent agent = store.get(id);
        if (agent == null) {
            return ResponseEntity.status(404).body(Map.of("error", "agent not found: " + id));
        }
        var denied = accessGuard == null ? null : accessGuard.requireAgentAccess(agent.ownerId());
        if (denied != null) return fromJaxRs(denied);
        return ResponseEntity.ok(agent);
    }

    @PostMapping
    public ResponseEntity<Object> create(@RequestBody(required = false) Agent body) {
        if (storeAdminDenied()) return storeAdminForbidden();
        if (body == null) return badRequest("agent must not be null");
        String id = body.id();
        if (id == null || id.isBlank()) id = slug(body.name());
        if ("build".equalsIgnoreCase(id) || "plan".equalsIgnoreCase(id)) {
            return ResponseEntity.status(403).body(Map.of("error", "built-in agent '" + id + "' cannot be created"));
        }
        if (!valid(id)) return badRequest("invalid agent id");
        String owner = accessGuard == null ? null : accessGuard.currentUser();
        Agent saved = store.save(id, withId(body, id, owner));
        exportAndReload(saved);
        return ResponseEntity.status(201).body(saved);
    }

    @PutMapping("/{id}")
    public ResponseEntity<Object> save(@PathVariable String id, @RequestBody(required = false) Agent body) {
        if (!valid(id)) return badRequest("invalid agent id");
        if ("build".equalsIgnoreCase(id) || "plan".equalsIgnoreCase(id)) {
            return ResponseEntity.status(403).body(Map.of("error", "built-in agent '" + id + "' cannot be edited"));
        }
        if (body == null) return badRequest("agent must not be null");
        Agent existing = store.get(id);
        if (existing != null) {
            var denied = accessGuard == null ? null : accessGuard.requireAgentAccess(existing.ownerId());
            if (denied != null) return fromJaxRs(denied);
        }
        String target = body.id();
        if (target != null && !target.isBlank() && !target.equals(id)) {
            if (!valid(target) || "build".equalsIgnoreCase(target) || "plan".equalsIgnoreCase(target)) {
                return badRequest("invalid agent id");
            }
            Agent targetExisting = store.get(target);
            if (targetExisting != null) {
                var denied = accessGuard == null ? null : accessGuard.requireAgentAccess(targetExisting.ownerId());
                if (denied != null) return fromJaxRs(denied);
            }
            String owner = targetExisting != null
                    ? targetExisting.ownerId()
                    : (existing == null
                            ? (accessGuard == null ? "" : accessGuard.currentUser())
                            : existing.ownerId());
            Agent saved = store.save(target, withId(body, target, owner));
            if (!store.delete(id)) {
                return ResponseEntity.status(409)
                        .body(Map.of("error", "agent rename could not remove the old id"));
            }
            exportAndReload(saved);
            return ResponseEntity.ok(saved);
        }
        String owner = resolveOwner(existing, body);
        Agent saved = store.save(id, withId(body, id, owner));
        exportAndReload(saved);
        return ResponseEntity.ok(saved);
    }

    @PostMapping("/permission-check")
    public ResponseEntity<Object> permissionCheck(@RequestBody(required = false) Agent body) {
        if (body == null) return badRequest("agent must not be null");
        List<String> tools = body.tools() == null ? List.of() : body.tools();
        List<String> denied = new ArrayList<>();
        List<String> ask = new ArrayList<>();
        List<Rule> rules;
        try {
            rules = new ArrayList<>(ContextBuilder.defaults(EngineConfig.permissionDefault()));
            if (body.permissions() != null) rules.addAll(body.permissions());
        } catch (RuntimeException e) {
            rules = List.of();
        }
        for (String tool : tools) {
            if (tool == null || tool.isBlank()) continue;
            Effect effect = PermissionRules.evaluate(rules, tool, "*");
            if (effect == Effect.DENY) denied.add(tool);
            else if (effect == Effect.ASK) ask.add(tool);
        }
        return ResponseEntity.ok(Map.of("deniedTools", denied, "askTools", ask,
                "permissionDefault", EngineConfig.permissionDefault()));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Object> delete(@PathVariable String id) {
        if (storeAdminDenied()) return storeAdminForbidden();
        if (!valid(id)) return badRequest("invalid agent id");
        if ("build".equalsIgnoreCase(id) || "plan".equalsIgnoreCase(id)) {
            return ResponseEntity.status(403).body(Map.of("error", "built-in agent '" + id + "' cannot be deleted"));
        }
        Agent existing = store.get(id);
        if (existing != null) {
            var denied = accessGuard == null ? null : accessGuard.requireAgentAccess(existing.ownerId());
            if (denied != null) return fromJaxRs(denied);
        }
        return ResponseEntity.ok(Map.of("deleted", store.delete(id)));
    }

    private void exportAndReload(Agent saved) {
        try {
            AgentMarkdownExporter.write(AgentMarkdownLoader.globalAgentDir(), saved);
        } catch (RuntimeException ignored) {
            // best effort
        }
        try {
            Engine current = engine.getIfAvailable();
            if (current != null) current.reloadConfig();
        } catch (RuntimeException ignored) {
            // best effort
        }
    }

    private boolean storeAdminDenied() {
        return adminOnlyStore && accessGuard != null && !accessGuard.isAdmin();
    }

    private static ResponseEntity<Object> storeAdminForbidden() {
        return ResponseEntity.status(403).body(Map.of("_tag", "Forbidden", "message", "admin role required"));
    }

    private static ResponseEntity<Object> fromJaxRs(jakarta.ws.rs.core.Response response) {
        return ResponseEntity.status(response.getStatus()).body(response.getEntity());
    }

    private static boolean valid(String id) {
        return id != null && ID.matcher(id).matches();
    }

    private static String slug(String name) {
        String base = name == null ? "" : name.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");
        return base.isBlank() ? "agent-" + System.currentTimeMillis() : base;
    }

    private static Agent withId(Agent agent, String id) {
        return withId(agent, id, agent.ownerId());
    }

    private String resolveOwner(Agent existing, Agent body) {
        String requested = body == null ? null : body.ownerId();
        String user = accessGuard == null ? null : accessGuard.currentUser();
        boolean admin = accessGuard != null && accessGuard.isAdmin();
        if (existing == null) {
            if (admin && requested != null && !requested.isBlank()) return requested;
            return user == null ? "" : user;
        }
        if (admin && requested != null && !requested.isBlank() && !requested.equals(existing.ownerId())) {
            return requested;
        }
        return existing.ownerId() == null ? "" : existing.ownerId();
    }

    private static Agent withId(Agent agent, String id, String owner) {
        String ownerId = owner == null ? agent.ownerId() : owner;
        return new Agent(id, agent.name(), agent.version(), agent.category(), agent.model(),
                agent.temperature(), agent.maxTokens(), agent.topP(), agent.tools(),
                agent.guardrailsInput(), agent.guardrailsOutput(), agent.hooks(), agent.jsonOutput(),
                agent.active(), agent.systemPrompt(), agent.responseSchema(),
                ownerId == null ? "" : ownerId, agent.rolesAllowed(),
                agent.mode() == null ? "all" : agent.mode(), agent.skills(),
                agent.maxTurns(), agent.maxCost(), agent.requiresHITL(),
                agent.permissions() == null ? List.of() : agent.permissions(),
                agent.dataPolicyRules() == null ? "" : agent.dataPolicyRules());
    }

    private static ResponseEntity<Object> badRequest(String message) {
        return ResponseEntity.badRequest().body(Map.of("error", message));
    }
}
