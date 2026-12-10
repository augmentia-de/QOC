package de.augmentia.qoc.host.http;

import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.http.Engine;
import de.augmentia.oc.engine.http.SessionAccessGuard;
import de.augmentia.oc.engine.http.TeamDtos;
import de.augmentia.oc.engine.http.TeamErrors;
import de.augmentia.qoc.team.api.HireId;
import de.augmentia.qoc.team.api.CreationId;
import de.augmentia.qoc.team.api.TeamAnswer;
import de.augmentia.qoc.team.api.TeamError;
import de.augmentia.qoc.team.api.TeamFacade;
import de.augmentia.qoc.team.api.TeamId;
import de.augmentia.qoc.team.api.TeamView;
import de.augmentia.qoc.team.api.IdempotencyKey;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Native port of the Quarkus {@code TeamResource}: teams, packs, sessions,
 * collaboration and hiring. Without a team implementation every route answers
 * 404, exactly like the Quarkus host with the optional module missing.
 */
@RestController
@RequestMapping("/api/teams")
public class TeamController {

    private final ObjectProvider<TeamFacade> team;
    private final SessionAccessGuard accessGuard;

    public TeamController(ObjectProvider<TeamFacade> team, SessionAccessGuard accessGuard) {
        this.team = team;
        this.accessGuard = accessGuard;
    }

    private TeamFacade facade() {
        TeamFacade available = team.getIfAvailable();
        if (available == null) throw new TeamError.NotFound("team module");
        return available;
    }

    private static TeamId teamId(String raw) {
        try {
            return new TeamId(raw);
        } catch (IllegalArgumentException e) {
            throw new TeamError.Invalid("invalid team id: " + raw);
        }
    }

    private static CreationId creationId(String raw) {
        try {
            return new CreationId(raw);
        } catch (IllegalArgumentException e) {
            throw new TeamError.Invalid("invalid creation id: " + raw);
        }
    }

    private static HireId hireId(String raw) {
        try {
            return new HireId(raw);
        } catch (IllegalArgumentException e) {
            throw new TeamError.Invalid("invalid hire id: " + raw);
        }
    }

    private static ResponseEntity<Object> fromJaxRs(jakarta.ws.rs.core.Response response) {
        return ResponseEntity.status(response.getStatus()).body(response.getEntity());
    }

    @GetMapping
    public ResponseEntity<Object> list(@RequestParam(required = false) String project) {
        try {
            List<TeamView> teams;
            if (project == null || project.isBlank()) {
                teams = facade().listAll(accessGuard.currentPrincipal());
            } else {
                de.augmentia.oc.engine.core.model.ProjectId id;
                try {
                    id = de.augmentia.oc.engine.core.model.ProjectId.parse(project);
                } catch (IllegalArgumentException e) {
                    throw new TeamError.Invalid("invalid project: " + project);
                }
                teams = facade().list(id, accessGuard.currentPrincipal());
            }
            return ResponseEntity.ok(teams.stream().map(TeamDtos.TeamSummaryDto::from).toList());
        } catch (TeamError e) {
            return fromJaxRs(TeamErrors.http(e));
        }
    }

    @GetMapping("/sessions/{sessionId}")
    public ResponseEntity<Object> sessionTeam(@PathVariable String sessionId) {
        try {
            SessionId session;
            try {
                session = SessionId.parse(sessionId);
            } catch (IllegalArgumentException e) {
                throw new TeamError.Invalid("invalid session id: " + sessionId);
            }
            var binding = facade().sessionOf(session);
            if (binding.isEmpty()) return ResponseEntity.status(404).build();
            String name = "";
            try {
                name = facade().find(binding.get().teamId(), accessGuard.currentPrincipal())
                        .map(view -> view.name()).orElse("");
            } catch (TeamError.Disabled ignored) {
                // The binding stays visible while teams are disabled.
            }
            return ResponseEntity.ok(new TeamDtos.SessionTeamDto(sessionId,
                    binding.get().teamId().value(), name));
        } catch (TeamError e) {
            return fromJaxRs(TeamErrors.http(e));
        }
    }

    @GetMapping("/{id}")
    public ResponseEntity<Object> get(@PathVariable String id) {
        try {
            return facade().find(teamId(id), accessGuard.currentPrincipal())
                    .map(view -> ResponseEntity.<Object>ok(TeamDtos.TeamViewDto.from(view)))
                    .orElseGet(() -> ResponseEntity.status(404).build());
        } catch (TeamError e) {
            return fromJaxRs(TeamErrors.http(e));
        }
    }

    @GetMapping("/packs/{packId}")
    public ResponseEntity<Object> pack(@PathVariable String packId) {
        try {
            return facade().pack(packId)
                    .map(view -> ResponseEntity.<Object>ok(view))
                    .orElseGet(() -> ResponseEntity.status(404).build());
        } catch (TeamError e) {
            return fromJaxRs(TeamErrors.http(e));
        }
    }

    @GetMapping("/{id}/hires")
    public ResponseEntity<Object> hires(@PathVariable String id) {
        try {
            return ResponseEntity.ok(facade().hires(teamId(id), accessGuard.currentPrincipal()));
        } catch (TeamError e) {
            return fromJaxRs(TeamErrors.http(e));
        }
    }

    @GetMapping("/agents")
    public ResponseEntity<Object> agentOptions(@RequestParam(required = false) String project) {
        try {
            if (project == null || project.isBlank()) {
                throw new TeamError.Invalid("project is required");
            }
            de.augmentia.oc.engine.core.model.ProjectId id;
            try {
                id = de.augmentia.oc.engine.core.model.ProjectId.parse(project);
            } catch (IllegalArgumentException e) {
                throw new TeamError.Invalid("invalid project: " + project);
            }
            return ResponseEntity.ok(facade().agents(id, accessGuard.currentPrincipal())
                    .stream().map(TeamDtos.AgentOptionDto::from).toList());
        } catch (TeamError e) {
            return fromJaxRs(TeamErrors.http(e));
        }
    }

    @PostMapping("/preview")
    public ResponseEntity<Object> preview(@RequestBody(required = false) TeamDtos.TeamSpecDto spec) {
        try {
            if (spec == null) throw new TeamError.Invalid("request body is required");
            return ResponseEntity.ok(facade().preview(spec.toSpec(), accessGuard.currentPrincipal()));
        } catch (TeamError e) {
            return fromJaxRs(TeamErrors.http(e));
        }
    }

    @PostMapping
    public ResponseEntity<Object> apply(@RequestBody(required = false) TeamDtos.TeamSpecDto spec,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey) {
        try {
            if (spec == null) throw new TeamError.Invalid("request body is required");
            IdempotencyKey key;
            try {
                key = idempotencyKey == null || idempotencyKey.isBlank() ? null : new IdempotencyKey(idempotencyKey);
            } catch (IllegalArgumentException e) {
                throw new TeamError.Invalid("invalid idempotency key");
            }
            return ResponseEntity.ok(TeamDtos.TeamResultDto.from(
                    facade().apply(spec.toSpec(), key, accessGuard.currentPrincipal())));
        } catch (TeamError e) {
            return fromJaxRs(TeamErrors.http(e));
        }
    }

    @PostMapping("/{id}/undo")
    public ResponseEntity<Object> undo(@PathVariable String id, @RequestParam(required = false) String creation) {
        try {
            if (creation == null || creation.isBlank()) throw new TeamError.Invalid("creation is required");
            return ResponseEntity.ok(facade().undo(creationId(creation), accessGuard.currentPrincipal()));
        } catch (TeamError e) {
            return fromJaxRs(TeamErrors.http(e));
        }
    }

    @PostMapping("/{id}/sessions")
    public ResponseEntity<Object> openSession(@PathVariable String id) {
        try {
            var session = facade().openSession(teamId(id), accessGuard.currentPrincipal());
            return ResponseEntity.ok(new TeamDtos.SessionTeamDto(session.sessionId().value(),
                    session.teamId().value(), ""));
        } catch (TeamError e) {
            return fromJaxRs(TeamErrors.http(e));
        }
    }

    @PostMapping("/{id}/sessions/{sessionId}/attach")
    public ResponseEntity<Object> attachSession(@PathVariable String id, @PathVariable String sessionId) {
        try {
            SessionId session;
            try {
                session = SessionId.parse(sessionId);
            } catch (IllegalArgumentException e) {
                throw new TeamError.Invalid("invalid session id: " + sessionId);
            }
            var attached = facade().attachSession(teamId(id), session, accessGuard.currentPrincipal());
            return ResponseEntity.ok(new TeamDtos.SessionTeamDto(attached.sessionId().value(),
                    attached.teamId().value(), ""));
        } catch (TeamError e) {
            return fromJaxRs(TeamErrors.http(e));
        }
    }

    @PostMapping("/{id}/route")
    public ResponseEntity<Object> route(@PathVariable String id,
            @RequestBody(required = false) TeamDtos.PromptDto prompt) {
        try {
            if (prompt == null) throw new TeamError.Invalid("request body is required");
            return ResponseEntity.ok(TeamDtos.CollaborationHintDto.from(
                    facade().route(teamId(id), prompt.requirePrompt(), accessGuard.currentPrincipal())));
        } catch (TeamError e) {
            return fromJaxRs(TeamErrors.http(e));
        }
    }

    @PostMapping("/{id}/answer")
    public ResponseEntity<Object> answer(@PathVariable String id,
            @RequestBody(required = false) TeamDtos.AnswerDto answer) {
        try {
            if (answer == null) throw new TeamError.Invalid("request body is required");
            String prompt = answer.requirePrompt();
            var hint = answer.toHint();
            TeamAnswer result = hint == null
                    ? facade().answerDirect(teamId(id), prompt, accessGuard.currentPrincipal())
                    : facade().answer(teamId(id), prompt, hint, accessGuard.currentPrincipal());
            return ResponseEntity.ok(TeamDtos.answerBody(result));
        } catch (TeamError e) {
            return fromJaxRs(TeamErrors.http(e));
        }
    }

    @PostMapping("/{id}/discuss")
    public ResponseEntity<Object> discuss(@PathVariable String id,
            @RequestBody(required = false) TeamDtos.PromptDto prompt) {
        try {
            if (prompt == null) throw new TeamError.Invalid("request body is required");
            TeamAnswer answer = facade().discuss(teamId(id), prompt.requirePrompt(), accessGuard.currentPrincipal());
            return ResponseEntity.ok(TeamDtos.answerBody(answer));
        } catch (TeamError e) {
            return fromJaxRs(TeamErrors.http(e));
        }
    }

    @PostMapping("/{id}/delegate")
    public ResponseEntity<Object> delegate(@PathVariable String id,
            @RequestBody(required = false) TeamDtos.PromptDto prompt) {
        try {
            if (prompt == null) throw new TeamError.Invalid("request body is required");
            TeamAnswer answer = facade().delegate(teamId(id), prompt.requirePrompt(), accessGuard.currentPrincipal());
            return ResponseEntity.ok(TeamDtos.answerBody(answer));
        } catch (TeamError e) {
            return fromJaxRs(TeamErrors.http(e));
        }
    }

    @PutMapping("/{id}/members/{agentId}")
    public ResponseEntity<Object> updateMember(@PathVariable String id, @PathVariable String agentId,
            @RequestBody(required = false) TeamDtos.MemberUpdateDto update) {
        try {
            if (update == null) throw new TeamError.Invalid("request body is required");
            de.augmentia.oc.engine.core.model.AgentId member;
            try {
                member = de.augmentia.oc.engine.core.model.AgentId.parse(agentId);
            } catch (IllegalArgumentException e) {
                throw new TeamError.Invalid("invalid agent id: " + agentId);
            }
            return ResponseEntity.ok(TeamDtos.AgentOptionDto.from(
                    facade().updateMember(teamId(id), member, update.prompt(), update.tools(),
                            accessGuard.currentPrincipal())));
        } catch (TeamError e) {
            return fromJaxRs(TeamErrors.http(e));
        }
    }

    @PostMapping("/{id}/hires")
    public ResponseEntity<Object> proposeHire(@PathVariable String id,
            @RequestBody(required = false) TeamDtos.HireProposalDto proposal) {
        try {
            if (proposal == null) throw new TeamError.Invalid("request body is required");
            return ResponseEntity.ok(TeamDtos.HireDecisionDto.from(
                    facade().proposeHire(teamId(id), proposal.toProposal(), accessGuard.currentPrincipal())));
        } catch (TeamError e) {
            return fromJaxRs(TeamErrors.http(e));
        }
    }

    @PostMapping("/hires/{hireId}/decision")
    public ResponseEntity<Object> decideHire(@PathVariable String hireId, @RequestParam boolean accept) {
        try {
            return ResponseEntity.ok(TeamDtos.HireDecisionDto.from(
                    facade().decideHire(hireId(hireId), accept, accessGuard.currentPrincipal())));
        } catch (TeamError e) {
            return fromJaxRs(TeamErrors.http(e));
        }
    }
}
