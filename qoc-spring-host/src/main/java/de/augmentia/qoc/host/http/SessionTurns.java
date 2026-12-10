package de.augmentia.qoc.host.http;

import de.augmentia.oc.engine.core.json.JsonValues;
import de.augmentia.oc.engine.core.json.Schema;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.http.Engine;
import de.augmentia.oc.engine.http.PromptResponse;
import org.springframework.http.ResponseEntity;

import java.util.LinkedHashMap;
import java.util.Map;

/** Maps engine turn results to Spring responses (port of {@code PromptResponses}). */
final class SessionTurns {

    private SessionTurns() {
    }

    static ResponseEntity<Object> registryBlocked(Engine engine) {
        if (engine == null || !engine.isRegistryMode()) return null;
        return ResponseEntity.status(503).body(Map.of(
                "_tag", "RegistryMode",
                "message", "execution is disabled in registry role; use the agent API"));
    }

    static ResponseEntity<Object> run(Engine engine, String id, String text, Option<Schema> responseSchema) {
        try {
            return promptResponse(engine.prompt(SessionId.parse(id), text, responseSchema));
        } catch (IllegalArgumentException e) {
            return badRequest(e.getMessage());
        } catch (IllegalStateException e) {
            return ResponseEntity.status(422).body(Map.of(
                    "_tag", "UnknownError", "message", String.valueOf(e.getMessage())));
        }
    }

    static ResponseEntity<Object> promptResponse(Engine.PromptResult result) {
        Object structured = result.structured().map(JsonValues::toJava).orElse(null);
        if (result.outcome() instanceof Engine.TurnOutcome.Busy busy) {
            return ResponseEntity.status(409).body(Map.of(
                    "_tag", "SessionBusyError",
                    "outcome", "BUSY",
                    "message", busy.message() == null ? "session is running" : busy.message()));
        }
        if (result.outcome() instanceof Engine.TurnOutcome.Refused refused) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("_tag", "TurnRefusedError");
            body.put("outcome", "REFUSED");
            body.put("reason", refused.reason());
            body.put("message", refused.detail());
            return ResponseEntity.status(422).body(body);
        }
        if (result.outcome() instanceof Engine.TurnOutcome.Failed failed) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("_tag", "TurnFailedError");
            body.put("outcome", "FAILED");
            body.put("retryable", failed.retryable());
            body.put("error", failed.error().type());
            body.put("message", failed.error().message());
            return ResponseEntity.status(failed.retryable() ? 503 : 502).body(body);
        }
        if (result.outcome() instanceof Engine.TurnOutcome.Terminated terminated) {
            return ResponseEntity.status(409).body(Map.of(
                    "_tag", "TurnTerminatedError",
                    "outcome", "TERMINATED",
                    "reason", terminated.reason().name()));
        }
        if (result.outcome() instanceof Engine.TurnOutcome.Cancelled) {
            return ResponseEntity.status(409).body(Map.of(
                    "_tag", "TurnCancelledError",
                    "outcome", "CANCELLED",
                    "message", "turn was cancelled"));
        }
        return ResponseEntity.ok(new PromptResponse(outcomeName(result.outcome()),
                result.finish(), result.inputTokens(), result.outputTokens(),
                result.text(), structured));
    }

    static String outcomeName(Engine.TurnOutcome outcome) {
        return switch (outcome) {
            case Engine.TurnOutcome.Completed ignored -> "COMPLETED";
            case Engine.TurnOutcome.Busy ignored -> "BUSY";
            case Engine.TurnOutcome.Refused ignored -> "REFUSED";
            case Engine.TurnOutcome.Failed ignored -> "FAILED";
            case Engine.TurnOutcome.Terminated ignored -> "TERMINATED";
            case Engine.TurnOutcome.Cancelled ignored -> "CANCELLED";
            case Engine.TurnOutcome.Paused ignored -> "PAUSED";
        };
    }

    static ResponseEntity<Object> badRequest(String message) {
        return ResponseEntity.badRequest().body(Map.of(
                "_tag", "InvalidRequestError",
                "message", message == null ? "invalid request" : message));
    }
}
