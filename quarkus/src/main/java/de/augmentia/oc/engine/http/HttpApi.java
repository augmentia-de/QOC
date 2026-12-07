package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.model.SessionId;
import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.subscription.MultiEmitter;

import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** HTTP/SSE surface of the engine (M14). */
@Path("/api")
@Produces(MediaType.APPLICATION_JSON)
public class HttpApi {

    private static final Logger LOG = Logger.getLogger(HttpApi.class);

    @Inject
    Engine engine;

    @Inject
    @ConfigProperty(name = "engine.sse.replay-limit", defaultValue = "2000")
    int replayLimit;

    @Inject
    @ConfigProperty(name = "engine.sse.live-buffer", defaultValue = "256")
    int liveBuffer;

    @Inject
    DurableApprovalSource durableApprovalSource;

    @Inject
    EventBus eventBus;

    @Inject
    SessionAccessGuard accessGuard;

    @GET
    @Path("/event")
    @Produces(MediaType.SERVER_SENT_EVENTS)
    public Multi<String> events(@QueryParam("session") String session,
                                @QueryParam("after") @DefaultValue("0") long after,
                                @QueryParam("live") @DefaultValue("true") boolean live) {
        try {
            SessionId id = SessionId.parse(session);
            Response denied = accessGuard.requireAccess(session);
            if (denied != null) {
                return Multi.createFrom().failure(new ForbiddenException(denied));
            }
            int replayCap = Math.max(1, Math.min(replayLimit, 10_000));
            List<String> replay = engine.events(id, after, replayCap).stream()
                    .map(engine::encode).toList();
            if (!live) return Multi.createFrom().items(replay.stream());
            return Multi.createFrom().emitter(emitter ->
                    pump(emitter, id.value(), "sse-" + id.value(), replay));
        } catch (IllegalArgumentException e) {
            return Multi.createFrom().failure(e);
        }
    }

    @GET
    @Path("/events")
    @Produces(MediaType.SERVER_SENT_EVENTS)
    public Multi<String> globalEvents() {
        if (accessGuard == null || !accessGuard.isAdmin()) {
            return Multi.createFrom().failure(
                    new jakarta.ws.rs.ForbiddenException("global events require admin role"));
        }
        return Multi.createFrom().emitter(emitter ->
                pump(emitter, "questions", "sse-questions", List.of()));
    }

    /**
     * Decouples the synchronous publisher from the SSE emitter. Replay is
     * emitted first; live events that arrive during replay are buffered and
     * drained afterwards, so ordering and gap-freedom are preserved.
     */
    private void pump(MultiEmitter<? super String> emitter, String channel,
                      String threadName, List<String> replay) {
        int capacity = Math.max(8, Math.min(liveBuffer, 4096));
        SseLiveBuffer buffer = new SseLiveBuffer(capacity);
        // Subscribe before replay so no live event can fall into the gap.
        Runnable unsubscribe = eventBus.subscribeLive(channel, buffer::offer);
        replay.forEach(emitter::emit);
        AtomicBoolean closed = new AtomicBoolean();
        Thread drain = Thread.ofVirtual().name(threadName).start(() -> {
            try {
                while (!closed.get()) {
                    String json = buffer.poll(1, TimeUnit.SECONDS);
                    if (json != null) emitter.emit(json);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException e) {
                if (!closed.get()) emitter.fail(e);
            }
        });
        emitter.onTermination(() -> {
            closed.set(true);
            unsubscribe.run();
            drain.interrupt();
            if (buffer.dropped() > 0) {
                LOG.warnf("SSE buffer overflow on %s: dropped %d event(s)",
                        channel, buffer.dropped());
            }
        });
    }

    @GET
    @Path("/approval/{token}")
    public Response getApproval(@PathParam("token") String token) {
        if (token == null || token.isBlank()) return badRequest("token required");
        String requestId = durableApprovalSource == null ? null : durableApprovalSource.findRequestIdByToken(
                DurableApprovalSource.sha256(token));
        if (requestId == null) {
            return Response.status(Response.Status.NOT_FOUND)
                    .entity(Map.of("_tag", "NotFound", "message", "approval not found or expired")).build();
        }
        return Response.ok(Map.of("requestId", requestId, "token", token)).build();
    }

    @POST
    @Path("/approval/{token}/reply")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response replyApproval(@PathParam("token") String token, ApprovalReplyRequest request) {
        if (token == null || token.isBlank()) return badRequest("token required");
        String decision = request == null || request.decision() == null ? "deny" : request.decision();
        String feedback = request == null ? null : request.feedback();
        boolean ok = durableApprovalSource != null
                && durableApprovalSource.resolve(token, decision, feedback);
        if (!ok) {
            return Response.status(Response.Status.NOT_FOUND)
                    .entity(Map.of("_tag", "NotFound", "message", "approval not found or already decided")).build();
        }
        // If approved, wake the paused session (best-effort, async).
        if (("approve".equalsIgnoreCase(decision) || "approved".equalsIgnoreCase(decision))
                && durableApprovalSource != null) {
            String sessionId = durableApprovalSource.sessionIdForToken(token);
            if (sessionId != null && !sessionId.isBlank()) {
                try {
                    SessionId sid = SessionId.parse(sessionId);
                    Thread.ofVirtual().name("resume-" + sessionId).start(() -> {
                        try {
                            engine.resume(sid);
                        } catch (RuntimeException e) {
                            java.util.logging.Logger.getLogger(HttpApi.class.getName())
                                    .warning("approval resume failed: " + e.getMessage());
                        }
                    });
                } catch (IllegalArgumentException ignored) {}
            }
        }
        return Response.ok(Map.of("status", "decided", "decision", decision)).build();
    }

    private static Response badRequest(String message) {
        return Response.status(Response.Status.BAD_REQUEST)
                .type(MediaType.APPLICATION_JSON)
                .entity(Map.of("_tag", "InvalidRequestError",
                        "message", message == null ? "invalid request" : message))
                .build();
    }

    public record ApprovalReplyRequest(String decision, String feedback) {}


}
