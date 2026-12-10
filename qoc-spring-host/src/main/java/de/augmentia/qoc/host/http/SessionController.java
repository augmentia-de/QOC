package de.augmentia.qoc.host.http;

import de.augmentia.oc.engine.core.json.JsonSchema;
import de.augmentia.oc.engine.core.json.JsonValues;
import de.augmentia.oc.engine.core.json.Result;
import de.augmentia.oc.engine.core.json.Schema;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.model.SessionInfo;
import de.augmentia.oc.engine.http.AgentCatalogue;
import de.augmentia.oc.engine.http.CommandRequest;
import de.augmentia.oc.engine.http.CreateSessionRequest;
import de.augmentia.oc.engine.http.Engine;
import de.augmentia.oc.engine.http.EngineConfig;
import de.augmentia.oc.engine.http.ForkRequest;
import de.augmentia.oc.engine.http.PromptRequest;
import de.augmentia.oc.engine.http.PromptResponse;
import de.augmentia.oc.engine.http.RunRequest;
import de.augmentia.oc.engine.http.SessionAccessGuard;
import de.augmentia.oc.engine.http.SwitchAgentRequest;
import de.augmentia.oc.engine.http.spi.WorkflowAgentProvider;
import de.augmentia.oc.engine.http.spi.WorkflowAgentView;
import de.augmentia.qoc.team.api.TeamError;
import de.augmentia.oc.engine.http.TeamErrors;
import de.augmentia.qoc.team.api.TeamFacade;
import de.augmentia.qoc.team.api.TeamSession;
import de.augmentia.qoc.team.port.TeamChatPort;
import de.augmentia.qoc.team.port.TeamChatResult;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Native port of the Quarkus {@code SessionResource}: session lifecycle,
 * prompts, resume, commands, fork, revert, compaction, tree, todo and
 * provenance.
 */
@RestController
@RequestMapping("/api")
public class SessionController {

    private final Engine engine;
    private final SessionAccessGuard accessGuard;
    private final AgentCatalogue agentCatalogue;
    private final ObjectProvider<WorkflowAgentProvider> workflowAgentProvider;
    private final ObjectProvider<TeamChatPort> teamChat;
    private final ObjectProvider<TeamFacade> teamFacade;
    private final String defaultAgent;

    public SessionController(Engine engine, SessionAccessGuard accessGuard, AgentCatalogue agentCatalogue,
            ObjectProvider<WorkflowAgentProvider> workflowAgentProvider,
            ObjectProvider<TeamChatPort> teamChat, ObjectProvider<TeamFacade> teamFacade,
            @Value("${engine.default-agent:build}") String defaultAgent) {
        this.engine = engine;
        this.accessGuard = accessGuard;
        this.agentCatalogue = agentCatalogue;
        this.workflowAgentProvider = workflowAgentProvider;
        this.teamChat = teamChat;
        this.teamFacade = teamFacade;
        this.defaultAgent = defaultAgent;
    }

    private String requestedAgent(String agent) {
        if (agent != null && !agent.isBlank()) return agent;
        if (defaultAgent != null && !defaultAgent.isBlank()) return defaultAgent;
        return null;
    }

    @PostMapping("/session")
    public ResponseEntity<Object> createSession(@RequestBody(required = false) CreateSessionRequest request,
            @RequestHeader(name = "X-QOC-User", required = false) String user) {
        ResponseEntity<Object> blocked = SessionTurns.registryBlocked(engine);
        if (blocked != null) return blocked;
        String principalUser = accessGuard.resolveUser(user);
        String mode = request == null ? null : request.mode();
        boolean retain = request != null && Boolean.TRUE.equals(request.retain());
        String agent = requestedAgent(request == null ? null : request.agent());
        if (agent != null && agent.startsWith("wf:")) {
            String resolved = resolveWorkflowAgent(agent);
            if (resolved != null) agent = resolved;
        }
        if (agent != null && !agent.isBlank()) {
            var agentDenied = accessGuard.requireAgent(agent);
            if (agentDenied != null) return fromJaxRs(agentDenied);
        }
        SessionId id = engine.createSession(agent, principalUser,
                mode == null ? "workspace" : mode, retain, accessGuard.currentRoles());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", id.value());
        engine.session(id).ifPresent(info -> body.put("data", sessionDto(info)));
        return ResponseEntity.ok(body);
    }

    @PostMapping("/session/{id}/agent")
    public ResponseEntity<Object> switchAgent(@PathVariable String id,
            @RequestBody(required = false) SwitchAgentRequest request) {
        var denied = accessGuard.requireAccess(id);
        if (denied != null) return fromJaxRs(denied);
        if (request == null || request.agent() == null || request.agent().isBlank()) {
            return SessionTurns.badRequest("agent must not be blank");
        }
        String selector = request.agent();
        if (selector.startsWith("wf:")) {
            String resolved = resolveWorkflowAgent(selector);
            if (resolved != null) selector = resolved;
        }
        var agentDenied = accessGuard.requireAgent(selector);
        if (agentDenied != null) return fromJaxRs(agentDenied);
        try {
            var selected = engine.switchAgent(SessionId.parse(id), selector);
            if (selected.isEmpty()) return ResponseEntity.status(404).build();
            var agent = selected.orElseThrow();
            return ResponseEntity.ok(Map.of("agent", agent.value(), "name", engine.agentName(agent)));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(409).body(Map.of(
                    "_tag", "SessionRunningError",
                    "message", e.getMessage() == null ? "session is running" : e.getMessage()));
        } catch (IllegalArgumentException e) {
            return SessionTurns.badRequest(e.getMessage() == null ? "invalid agent" : e.getMessage());
        }
    }

    @DeleteMapping("/session/{id}")
    public ResponseEntity<Object> deleteSession(@PathVariable String id) {
        try {
            var info = engine.session(SessionId.parse(id));
            if (info.isPresent() && !accessGuard.isOwner(info.orElseThrow(), accessGuard.currentUser())) {
                return ResponseEntity.status(403).build();
            }
            boolean deleted = engine.deleteSession(SessionId.parse(id));
            if (!deleted) return ResponseEntity.status(404).build();
            return ResponseEntity.noContent().build();
        } catch (IllegalStateException e) {
            return ResponseEntity.status(409).body(Map.of(
                    "_tag", "SessionRunningError",
                    "message", e.getMessage() == null ? "session is running" : e.getMessage()));
        } catch (IllegalArgumentException e) {
            return SessionTurns.badRequest("invalid session id");
        }
    }

    @GetMapping("/session")
    public Map<String, Object> listSessions() {
        String current = accessGuard.currentUser();
        List<Map<String, Object>> data = engine.listSessions(current, accessGuard.isAdmin()).stream()
                .map(this::sessionDto)
                .toList();
        return Map.of("data", data);
    }

    @GetMapping("/session/{id}")
    public ResponseEntity<Object> session(@PathVariable String id) {
        try {
            var info = engine.session(SessionId.parse(id));
            if (info.isEmpty()) return ResponseEntity.status(404).build();
            if (!accessGuard.isOwner(info.orElseThrow(), accessGuard.currentUser())) {
                return ResponseEntity.status(403).build();
            }
            return ResponseEntity.ok(sessionDto(info.orElseThrow()));
        } catch (IllegalArgumentException e) {
            return SessionTurns.badRequest("invalid session id");
        }
    }

    @PostMapping("/run")
    public ResponseEntity<Object> run(@RequestBody(required = false) RunRequest request,
            @RequestHeader(name = "X-QOC-User", required = false) String user) {
        ResponseEntity<Object> blocked = SessionTurns.registryBlocked(engine);
        if (blocked != null) return blocked;
        if (request == null || request.prompt() == null || request.prompt().isBlank()) {
            return SessionTurns.badRequest("prompt must not be blank");
        }
        String mode = request.mode() == null || request.mode().isBlank() ? "workspace" : request.mode();
        boolean retain = Boolean.TRUE.equals(request.retain());
        String agent = requestedAgent(request.agent());
        if (agent != null && !agent.isBlank()) {
            var agentDenied = accessGuard.requireAgent(agent);
            if (agentDenied != null) return fromJaxRs(agentDenied);
        }
        String principalUser = accessGuard.resolveUser(user);
        if (principalUser == null || principalUser.isBlank()) principalUser = "anonymous";
        SessionId id = engine.createSession(request.agent(), principalUser, mode, retain,
                accessGuard.currentRoles());
        try {
            Engine.PromptResult result = engine.prompt(id, request.prompt(), Option.none());
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("sessionId", id.value());
            body.put("text", result.text());
            body.put("finish", result.finish());
            body.put("inputTokens", result.inputTokens());
            body.put("outputTokens", result.outputTokens());
            return ResponseEntity.ok(body);
        } catch (RuntimeException e) {
            return ResponseEntity.status(500).body(Map.of("_tag", "RunFailed", "message", e.getMessage()));
        }
    }

    @PostMapping("/session/{id}/resume")
    public ResponseEntity<Object> resume(@PathVariable String id) {
        ResponseEntity<Object> blocked = SessionTurns.registryBlocked(engine);
        if (blocked != null) return blocked;
        var denied = accessGuard.requireAccess(id);
        if (denied != null) return fromJaxRs(denied);
        try {
            Engine.PromptResult result = engine.resume(SessionId.parse(id));
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("text", result.text());
            body.put("finish", result.finish());
            body.put("inputTokens", result.inputTokens());
            body.put("outputTokens", result.outputTokens());
            return ResponseEntity.ok(body);
        } catch (IllegalArgumentException e) {
            return SessionTurns.badRequest(e.getMessage());
        } catch (IllegalStateException e) {
            return ResponseEntity.status(409).body(Map.of("_tag", "Conflict", "message", e.getMessage()));
        } catch (RuntimeException e) {
            return ResponseEntity.status(500).body(Map.of("_tag", "ResumeFailed", "message", e.getMessage()));
        }
    }

    @PostMapping("/session/{id}/prompt")
    public ResponseEntity<Object> prompt(@PathVariable String id,
            @RequestBody(required = false) PromptRequest request) {
        ResponseEntity<Object> blocked = SessionTurns.registryBlocked(engine);
        if (blocked != null) return blocked;
        var denied = accessGuard.requireAccess(id);
        if (denied != null) return fromJaxRs(denied);
        if (request == null || request.text() == null || request.text().isBlank()) {
            return SessionTurns.badRequest("text must not be blank");
        }
        Option<Schema> responseSchema = Option.none();
        if (request.responseSchema() != null) {
            Result<Schema> parsed = JsonSchema.parse(JsonValues.fromJava(request.responseSchema()));
            if (parsed instanceof Result.Err<Schema> error) {
                return SessionTurns.badRequest("invalid responseSchema at " + error.error().path()
                        + ": " + error.error().message());
            }
            responseSchema = Option.some(parsed.valueOrNull());
        }
        SessionId session;
        try {
            session = SessionId.parse(id);
        } catch (IllegalArgumentException e) {
            return SessionTurns.badRequest("invalid session id");
        }
        TeamChatPort chat = teamChat.getIfAvailable();
        if (chat != null && chat.handles(session)) {
            try {
                TeamChatResult result = chat.prompt(session, request.text(), accessGuard.currentPrincipal());
                return ResponseEntity.ok(new PromptResponse("COMPLETED", result.finish(),
                        result.inputTokens(), result.outputTokens(), result.text(), null));
            } catch (TeamError e) {
                return fromJaxRs(TeamErrors.http(e));
            }
        }
        return SessionTurns.run(engine, id, request.text(), responseSchema);
    }

    @PostMapping("/session/{id}/command")
    public ResponseEntity<Object> command(@PathVariable String id,
            @RequestBody(required = false) CommandRequest request) {
        ResponseEntity<Object> blocked = SessionTurns.registryBlocked(engine);
        if (blocked != null) return blocked;
        var denied = accessGuard.requireAccess(id);
        if (denied != null) return fromJaxRs(denied);
        if (request == null || request.name() == null || request.name().isBlank()) {
            return SessionTurns.badRequest("name must not be blank");
        }
        try {
            String arguments = request.arguments() == null ? "" : request.arguments();
            Engine.PromptResult result = engine.command(SessionId.parse(id), request.name(), arguments);
            return SessionTurns.promptResponse(result);
        } catch (IllegalArgumentException e) {
            return SessionTurns.badRequest(e.getMessage());
        }
    }

    @PostMapping("/session/{id}/title")
    public ResponseEntity<Object> title(@PathVariable String id) {
        var denied = accessGuard.requireAccess(id);
        if (denied != null) return fromJaxRs(denied);
        try {
            String title = engine.generateTitle(SessionId.parse(id));
            return ResponseEntity.ok(Map.of("title", title == null ? "" : title));
        } catch (IllegalArgumentException e) {
            return SessionTurns.badRequest("invalid session id");
        }
    }

    @GetMapping("/session/{id}/todo")
    public ResponseEntity<Object> todos(@PathVariable String id) {
        var denied = accessGuard.requireAccess(id);
        if (denied != null) return fromJaxRs(denied);
        try {
            return ResponseEntity.ok(Map.of("data", engine.todos(SessionId.parse(id))));
        } catch (IllegalArgumentException e) {
            return SessionTurns.badRequest(e.getMessage());
        }
    }

    @PostMapping("/session/{id}/revert")
    public ResponseEntity<Object> revert(@PathVariable String id) {
        var denied = accessGuard.requireAccess(id);
        if (denied != null) return fromJaxRs(denied);
        try {
            de.augmentia.oc.engine.runtime.session.revert.RevertResult result = engine.revert(SessionId.parse(id));
            if (result instanceof de.augmentia.oc.engine.runtime.session.revert.RevertResult.Failed failed) {
                return ResponseEntity.status(422).body(Map.of("_tag", "UnknownError", "message", failed.message()));
            }
            return ResponseEntity.ok(Map.of("reverted", true));
        } catch (IllegalArgumentException e) {
            return SessionTurns.badRequest(e.getMessage());
        } catch (IllegalStateException e) {
            return ResponseEntity.status(422).body(Map.of("_tag", "UnknownError", "message", e.getMessage()));
        }
    }

    @PostMapping("/session/{id}/compact")
    public ResponseEntity<Object> compact(@PathVariable String id) {
        var denied = accessGuard.requireAccess(id);
        if (denied != null) return fromJaxRs(denied);
        try {
            de.augmentia.oc.engine.runtime.compaction.CompactionResult result = engine.compact(SessionId.parse(id));
            return switch (result) {
                case de.augmentia.oc.engine.runtime.compaction.CompactionResult.Compacted compacted ->
                        ResponseEntity.ok(Map.of("compacted", true, "summary", compacted.summary()));
                case de.augmentia.oc.engine.runtime.compaction.CompactionResult.AlreadyInProgress ignored ->
                        ResponseEntity.status(409).body(Map.of("message", "compaction already in progress"));
                case de.augmentia.oc.engine.runtime.compaction.CompactionResult.NothingToDo ignored ->
                        ResponseEntity.ok(Map.of("compacted", false, "reason", "nothing to compact"));
                case de.augmentia.oc.engine.runtime.compaction.CompactionResult.Unchanged ignored ->
                        ResponseEntity.ok(Map.of("compacted", false, "reason", "empty summary, unchanged"));
                case de.augmentia.oc.engine.runtime.compaction.CompactionResult.Failed failed ->
                        ResponseEntity.status(422).body(Map.of("_tag", "UnknownError", "message", failed.message()));
                case de.augmentia.oc.engine.runtime.compaction.CompactionResult.PredecessorMissing missing ->
                        ResponseEntity.status(422).body(Map.of("_tag", "CompactionError", "message", missing.message()));
            };
        } catch (IllegalArgumentException e) {
            return SessionTurns.badRequest(e.getMessage());
        } catch (IllegalStateException e) {
            return ResponseEntity.status(422).body(Map.of("_tag", "UnknownError", "message", e.getMessage()));
        }
    }

    @GetMapping("/session/{id}/tree")
    public ResponseEntity<Object> tree(@PathVariable String id) {
        var denied = accessGuard.requireAccess(id);
        if (denied != null) return fromJaxRs(denied);
        try {
            return ResponseEntity.ok(engine.tree(SessionId.parse(id)));
        } catch (IllegalArgumentException e) {
            return SessionTurns.badRequest(e.getMessage());
        }
    }

    @PostMapping("/session/{id}/move")
    public ResponseEntity<Object> moveSession(@PathVariable String id,
            @RequestBody(required = false) Map<String, String> body) {
        var denied = accessGuard.requireAccess(id);
        if (denied != null) return fromJaxRs(denied);
        if (body == null || body.get("directory") == null || body.get("directory").isBlank()) {
            return SessionTurns.badRequest("directory must not be blank");
        }
        try {
            String result = engine.moveSession(SessionId.parse(id), body.get("directory").trim());
            return ResponseEntity.ok(Map.of("directory", result));
        } catch (IllegalArgumentException e) {
            return SessionTurns.badRequest(e.getMessage() == null ? "invalid session or directory" : e.getMessage());
        } catch (IllegalStateException e) {
            return ResponseEntity.status(409).body(Map.of("_tag", "SessionRunningError", "message", e.getMessage()));
        }
    }

    @PostMapping("/session/{id}/fork")
    public ResponseEntity<Object> fork(@PathVariable String id,
            @RequestBody(required = false) ForkRequest request) {
        var denied = accessGuard.requireAccess(id);
        if (denied != null) return fromJaxRs(denied);
        if (request == null || request.boundary() == null || request.boundary().isBlank()) {
            return SessionTurns.badRequest("boundary must not be blank");
        }
        try {
            String forkAgent = request.agent();
            if (forkAgent != null && forkAgent.startsWith("wf:")) {
                String resolved = resolveWorkflowAgent(forkAgent);
                if (resolved != null) forkAgent = resolved;
            }
            SessionId child = engine.fork(SessionId.parse(id), request.boundary(),
                    request.directory(), forkAgent);
            return ResponseEntity.ok(Map.of("id", child.value()));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(409).body(Map.of(
                    "_tag", "SessionRunningError",
                    "message", e.getMessage() == null ? "session is running" : e.getMessage()));
        } catch (IllegalArgumentException e) {
            return SessionTurns.badRequest(e.getMessage());
        }
    }

    @PostMapping("/session/{id}/interrupt")
    public ResponseEntity<Object> interrupt(@PathVariable String id) {
        var denied = accessGuard.requireAccess(id);
        if (denied != null) return fromJaxRs(denied);
        try {
            return ResponseEntity.ok(Map.of("interrupted", engine.interrupt(SessionId.parse(id))));
        } catch (IllegalArgumentException e) {
            return SessionTurns.badRequest("invalid session id");
        }
    }

    @GetMapping("/session/{id}/running")
    public ResponseEntity<Object> running(@PathVariable String id) {
        var denied = accessGuard.requireAccess(id);
        if (denied != null) return fromJaxRs(denied);
        try {
            return ResponseEntity.ok(Map.of("running", engine.isRunning(SessionId.parse(id))));
        } catch (IllegalArgumentException e) {
            return SessionTurns.badRequest("invalid session id");
        }
    }

    @GetMapping("/session/{id}/provenance")
    public ResponseEntity<Object> provenance(@PathVariable String id,
            @RequestParam(required = false) String messageId) {
        ResponseEntity<Object> blocked = SessionTurns.registryBlocked(engine);
        if (blocked != null) return blocked;
        var denied = accessGuard == null ? null : accessGuard.requireAccess(id);
        if (denied != null) return fromJaxRs(denied);
        if (engine.qocEngine() == null || engine.qocEngine().provenanceStore() == null) {
            return ResponseEntity.ok(List.of());
        }
        try {
            SessionId session = SessionId.parse(id);
            List<de.augmentia.oc.engine.core.model.ProvenanceRecord> records;
            if (messageId != null && !messageId.isBlank()) {
                records = engine.qocEngine().provenanceStore().byMessage(session,
                        de.augmentia.oc.engine.core.model.MessageId.parse(messageId));
            } else {
                records = engine.qocEngine().provenanceStore().bySession(session, 50);
            }
            return ResponseEntity.ok(records);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("_tag", "BadRequest", "message", e.getMessage()));
        }
    }

    // ------------------------------------------------------------------

    private Map<String, Object> sessionDto(SessionInfo info) {
        TeamFacade facade = teamFacade.getIfAvailable();
        if (facade == null) return sessionDto(info, "", "");
        try {
            Optional<TeamSession> binding = facade.sessionOf(info.id());
            if (binding.isEmpty()) return sessionDto(info, "", "");
            String name = "";
            try {
                name = facade.find(binding.get().teamId(), accessGuard.currentPrincipal())
                        .map(view -> view.name()).orElse("");
            } catch (RuntimeException ignored) {
                // Flag off or access lost: keep the binding visible without a name.
            }
            return sessionDto(info, binding.get().teamId().value(), name);
        } catch (RuntimeException e) {
            return sessionDto(info, "", "");
        }
    }

    private static Map<String, Object> sessionDto(SessionInfo info, String teamId, String teamName) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("id", info.id().value());
        dto.put("title", info.title());
        dto.put("agent", info.agent().value());
        dto.put("directory", info.location().directory().toString());
        dto.put("cost", info.cost().toString());
        dto.put("tokens", info.tokens().total());
        dto.put("created", info.created() == null ? "" : info.created().toString());
        dto.put("teamId", teamId == null ? "" : teamId);
        dto.put("teamName", teamName == null ? "" : teamName);
        return dto;
    }

    private String resolveWorkflowAgent(String selector) {
        if (selector == null || !selector.startsWith("wf:")) return null;
        String lookup = selector.substring(3);
        try {
            WorkflowAgentProvider provider = workflowAgentProvider.getIfAvailable();
            WorkflowAgentView view = provider == null ? null : provider.find(lookup);
            if (view == null || agentCatalogue == null) return null;
            if (agentCatalogue.config(view.name()) == null && agentCatalogue.config(lookup) == null) {
                EngineConfig.AgentConfig config = new EngineConfig.AgentConfig(
                        view.name(),
                        view.systemPrompt() == null || view.systemPrompt().isBlank() ? null : view.systemPrompt(),
                        !view.active(),
                        view.mode() == null ? "all" : view.mode(),
                        view.model() == null || view.model().isBlank() ? null : view.model(),
                        0,
                        view.tools() == null ? List.of("*") : view.tools(),
                        List.of(),
                        view.permissions() == null ? List.of() : view.permissions(),
                        List.of("*"),
                        view.rolesAllowed() == null || view.rolesAllowed().isEmpty()
                                ? List.of("*") : view.rolesAllowed());
                agentCatalogue.define(view.name(), config, EngineConfig.AgentSkillsConfig.fromPolicy(view.skills()));
            }
            de.augmentia.oc.engine.core.model.AgentId resolved = agentCatalogue.resolve(view.name());
            return resolved == null ? null : resolved.value();
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static ResponseEntity<Object> fromJaxRs(jakarta.ws.rs.core.Response response) {
        return ResponseEntity.status(response.getStatus()).body(response.getEntity());
    }
}
