package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.model.ProjectId;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.qoc.team.api.CreationId;
import de.augmentia.qoc.team.api.HireId;
import de.augmentia.qoc.team.api.IdempotencyKey;
import de.augmentia.qoc.team.api.TeamAnswer;
import de.augmentia.qoc.team.api.TeamError;
import de.augmentia.qoc.team.api.TeamFacade;
import de.augmentia.qoc.team.api.TeamId;
import de.augmentia.qoc.team.api.TeamView;

import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * Team HTTP API. The resource imports only {@code qoc-team-api}: without an
 * implementation the routes answer 404; with an implementation and the flag
 * off they answer 409 {@code team_disabled}.
 */
@Path("/api/teams")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class TeamResource {

    @Inject
    Instance<TeamFacade> team;

    @Inject
    SessionAccessGuard accessGuard;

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

    private TeamFacade facade() {
        if (team == null || !team.isResolvable()) throw new TeamError.NotFound("team module");
        return team.get();
    }

    @GET
    public Response list(@QueryParam("project") String project) {
        try {
            java.util.List<de.augmentia.qoc.team.api.TeamView> teams;
            if (project == null || project.isBlank()) {
                teams = facade().listAll(accessGuard.currentPrincipal());
            } else {
                ProjectId id;
                try {
                    id = ProjectId.parse(project);
                } catch (IllegalArgumentException e) {
                    throw new TeamError.Invalid("invalid project: " + project);
                }
                teams = facade().list(id, accessGuard.currentPrincipal());
            }
            return Response.ok(teams.stream().map(TeamDtos.TeamSummaryDto::from).toList()).build();
        } catch (TeamError e) {
            return TeamErrors.http(e);
        }
    }

    /** Team binding of one session; 404 for an ordinary single-agent session. */
    @GET
    @Path("/sessions/{sessionId}")
    public Response sessionTeam(@PathParam("sessionId") String sessionId) {
        try {
            SessionId session;
            try {
                session = SessionId.parse(sessionId);
            } catch (IllegalArgumentException e) {
                throw new TeamError.Invalid("invalid session id: " + sessionId);
            }
            var binding = facade().sessionOf(session);
            if (binding.isEmpty()) {
                return Response.status(Response.Status.NOT_FOUND).build();
            }
            String name = "";
            try {
                name = facade().find(binding.get().teamId(), accessGuard.currentPrincipal())
                        .map(view -> view.name()).orElse("");
            } catch (TeamError.Disabled ignored) {
                // The binding stays visible while teams are disabled; the
                // prompt path then returns 409 team_disabled.
            }
            return Response.ok(new TeamDtos.SessionTeamDto(sessionId,
                    binding.get().teamId().value(), name)).build();
        } catch (TeamError e) {
            return TeamErrors.http(e);
        }
    }

    @GET
    @Path("/{id}")
    public Response get(@PathParam("id") String id) {
        try {
            return facade().find(teamId(id), accessGuard.currentPrincipal())
                    .map(view -> Response.ok(TeamDtos.TeamViewDto.from(view)).build())
                    .orElseGet(() -> Response.status(Response.Status.NOT_FOUND).build());
        } catch (TeamError e) {
            return TeamErrors.http(e);
        }
    }

    /**
     * Deletes a team the caller owns. {@code agents=true} removes the member
     * agents too; the response reports which agents were removed and kept.
     */
    @DELETE
    @Path("/{id}")
    public Response delete(@PathParam("id") String id, @QueryParam("agents") boolean agents) {
        try {
            return Response.ok(TeamDtos.TeamDeletionDto.from(
                    facade().delete(teamId(id), agents, accessGuard.currentPrincipal()))).build();
        } catch (TeamError e) {
            return TeamErrors.http(e);
        }
    }

    /**
     * One pack by id, content only. The UI renders the ask form and the
     * planned slots from this view before it calls {@code preview}/{@code apply}.
     */
    @GET
    @Path("/packs/{packId}")
    public Response pack(@PathParam("packId") String packId) {
        try {
            return facade().pack(packId)
                    .map(view -> Response.ok(view).build())
                    .orElseGet(() -> Response.status(Response.Status.NOT_FOUND).build());
        } catch (TeamError e) {
            return TeamErrors.http(e);
        }
    }

    /** Pending hire proposals of one team: the owner's inbox in the UI. */
    @GET
    @Path("/{id}/hires")
    public Response hires(@PathParam("id") String id) {
        try {
            return Response.ok(facade().hires(teamId(id), accessGuard.currentPrincipal())).build();
        } catch (TeamError e) {
            return TeamErrors.http(e);
        }
    }

    /**
     * Catalogue agents the caller may use as team members for a project,
     * with tools and the persistence flag. The UI renders its member picker
     * from this list; the team spec itself never carries tools or rights.
     */
    @GET
    @Path("/agents")
    public Response agentOptions(@QueryParam("project") String project) {
        try {
            if (project == null || project.isBlank()) {
                throw new TeamError.Invalid("project is required");
            }
            ProjectId id;
            try {
                id = ProjectId.parse(project);
            } catch (IllegalArgumentException e) {
                throw new TeamError.Invalid("invalid project: " + project);
            }
            return Response.ok(facade().agents(id, accessGuard.currentPrincipal())
                    .stream().map(TeamDtos.AgentOptionDto::from).toList()).build();
        } catch (TeamError e) {
            return TeamErrors.http(e);
        }
    }

    @POST
    @Path("/preview")
    public Response preview(TeamDtos.TeamSpecDto spec) {
        try {
            if (spec == null) throw new TeamError.Invalid("request body is required");
            return Response.ok(facade().preview(spec.toSpec(), accessGuard.currentPrincipal())).build();
        } catch (TeamError e) {
            return TeamErrors.http(e);
        }
    }

    @POST
    public Response apply(TeamDtos.TeamSpecDto spec,
                          @HeaderParam("Idempotency-Key") String idempotencyKey) {
        try {
            if (spec == null) throw new TeamError.Invalid("request body is required");
            IdempotencyKey key;
            try {
                key = idempotencyKey == null || idempotencyKey.isBlank()
                        ? null : new IdempotencyKey(idempotencyKey);
            } catch (IllegalArgumentException e) {
                throw new TeamError.Invalid("invalid idempotency key");
            }
            return Response.ok(TeamDtos.TeamResultDto.from(
                    facade().apply(spec.toSpec(), key, accessGuard.currentPrincipal()))).build();
        } catch (TeamError e) {
            return TeamErrors.http(e);
        }
    }

    @POST
    @Path("/{id}/undo")
    public Response undo(@PathParam("id") String id, @QueryParam("creation") String creation) {
        try {
            if (creation == null || creation.isBlank()) {
                throw new TeamError.Invalid("creation is required");
            }
            return Response.ok(facade().undo(creationId(creation),
                    accessGuard.currentPrincipal())).build();
        } catch (TeamError e) {
            return TeamErrors.http(e);
        }
    }

    @POST
    @Path("/{id}/sessions")
    public Response openSession(@PathParam("id") String id) {
        try {
            var session = facade().openSession(teamId(id), accessGuard.currentPrincipal());
            return Response.ok(new TeamDtos.SessionTeamDto(session.sessionId().value(),
                    session.teamId().value(), "")).build();
        } catch (TeamError e) {
            return TeamErrors.http(e);
        }
    }

    @POST
    @Path("/{id}/sessions/{sessionId}/attach")
    public Response attachSession(@PathParam("id") String id, @PathParam("sessionId") String sessionId) {
        try {
            SessionId session;
            try {
                session = SessionId.parse(sessionId);
            } catch (IllegalArgumentException e) {
                throw new TeamError.Invalid("invalid session id: " + sessionId);
            }
            var attached = facade().attachSession(teamId(id), session,
                    accessGuard.currentPrincipal());
            return Response.ok(new TeamDtos.SessionTeamDto(attached.sessionId().value(),
                    attached.teamId().value(), "")).build();
        } catch (TeamError e) {
            return TeamErrors.http(e);
        }
    }

    @POST
    @Path("/{id}/route")
    public Response route(@PathParam("id") String id, TeamDtos.PromptDto prompt) {
        try {
            if (prompt == null) throw new TeamError.Invalid("request body is required");
            return Response.ok(TeamDtos.CollaborationHintDto.from(
                    facade().route(teamId(id), prompt.requirePrompt(),
                            accessGuard.currentPrincipal()))).build();
        } catch (TeamError e) {
            return TeamErrors.http(e);
        }
    }

    @POST
    @Path("/{id}/answer")
    public Response answer(@PathParam("id") String id, TeamDtos.AnswerDto answer) {
        try {
            if (answer == null) throw new TeamError.Invalid("request body is required");
            String prompt = answer.requirePrompt();
            var hint = answer.toHint();
            TeamAnswer result = hint == null
                    ? facade().answerDirect(teamId(id), prompt, accessGuard.currentPrincipal())
                    : facade().answer(teamId(id), prompt, hint, accessGuard.currentPrincipal());
            return Response.ok(TeamDtos.answerBody(result)).build();
        } catch (TeamError e) {
            return TeamErrors.http(e);
        }
    }

    @POST
    @Path("/{id}/discuss")
    public Response discuss(@PathParam("id") String id, TeamDtos.PromptDto prompt) {
        try {
            if (prompt == null) throw new TeamError.Invalid("request body is required");
            TeamAnswer answer = facade().discuss(teamId(id), prompt.requirePrompt(),
                    accessGuard.currentPrincipal());
            return Response.ok(TeamDtos.answerBody(answer)).build();
        } catch (TeamError e) {
            return TeamErrors.http(e);
        }
    }

    @POST
    @Path("/{id}/delegate")
    public Response delegate(@PathParam("id") String id, TeamDtos.PromptDto prompt) {
        try {
            if (prompt == null) throw new TeamError.Invalid("request body is required");
            TeamAnswer answer = facade().delegate(teamId(id), prompt.requirePrompt(),
                    accessGuard.currentPrincipal());
            return Response.ok(TeamDtos.answerBody(answer)).build();
        } catch (TeamError e) {
            return TeamErrors.http(e);
        }
    }

    @PUT
    @Path("/{id}/members/{agentId}")
    public Response updateMember(@PathParam("id") String id,
                                 @PathParam("agentId") String agentId,
                                 TeamDtos.MemberUpdateDto update) {
        try {
            if (update == null) throw new TeamError.Invalid("request body is required");
            de.augmentia.oc.engine.core.model.AgentId member;
            try {
                member = de.augmentia.oc.engine.core.model.AgentId.parse(agentId);
            } catch (IllegalArgumentException e) {
                throw new TeamError.Invalid("invalid agent id: " + agentId);
            }
            return Response.ok(TeamDtos.AgentOptionDto.from(
                    facade().updateMember(teamId(id), member, update.prompt(), update.tools(),
                            accessGuard.currentPrincipal()))).build();
        } catch (TeamError e) {
            return TeamErrors.http(e);
        }
    }

    @POST
    @Path("/{id}/hires")
    public Response proposeHire(@PathParam("id") String id, TeamDtos.HireProposalDto proposal) {
        try {
            if (proposal == null) throw new TeamError.Invalid("request body is required");
            return Response.ok(TeamDtos.HireDecisionDto.from(
                    facade().proposeHire(teamId(id), proposal.toProposal(),
                            accessGuard.currentPrincipal()))).build();
        } catch (TeamError e) {
            return TeamErrors.http(e);
        }
    }

    @POST
    @Path("/hires/{hireId}/decision")
    public Response decideHire(@PathParam("hireId") String hireId,
                               @QueryParam("accept") boolean accept) {
        try {
            return Response.ok(TeamDtos.HireDecisionDto.from(
                    facade().decideHire(hireId(hireId), accept,
                            accessGuard.currentPrincipal()))).build();
        } catch (TeamError e) {
            return TeamErrors.http(e);
        }
    }
}
