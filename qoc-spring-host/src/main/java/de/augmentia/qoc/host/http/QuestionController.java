package de.augmentia.qoc.host.http;

import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.port.human.QuestionSource;
import de.augmentia.oc.engine.http.DurableQuestionSource;
import de.augmentia.oc.engine.http.Engine;
import de.augmentia.oc.engine.http.SessionAccessGuard;
import de.augmentia.oc.engine.http.WebQuestionSource;
import de.augmentia.oc.engine.http.security.PrincipalContext;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Native port of the Quarkus {@code QuestionResource}: pending questions,
 * answers, the inbox listing and the token-based e-mail flow.
 *
 * <p>HTTP layer is Spring MVC; the services behind it are the QOC beans
 * (durable question source, engine, access guard).</p>
 */
@RestController
@RequestMapping("/api")
public class QuestionController {

    private final Engine engine;
    private final DurableQuestionSource questionSource;
    private final SessionAccessGuard accessGuard;
    private final PrincipalContext principalContext;

    public QuestionController(Engine engine, DurableQuestionSource questionSource,
            SessionAccessGuard accessGuard, PrincipalContext principalContext) {
        this.engine = engine;
        this.questionSource = questionSource;
        this.accessGuard = accessGuard;
        this.principalContext = principalContext;
    }

    @GetMapping("/session/{id}/question")
    public ResponseEntity<Map<String, Object>> pendingQuestion(@PathVariable String id,
            @RequestParam(defaultValue = "false") boolean includeChildren) {
        ResponseEntity<Map<String, Object>> denied = requireAccess(id);
        if (denied != null) return denied;
        try {
            if (includeChildren) {
                var pending = engine.pendingQuestionsForChildren(SessionId.parse(id));
                if (pending.isEmpty()) {
                    return ResponseEntity.ok(Map.of("id", "", "sessionId", id, "questions", List.of()));
                }
                var question = pending.getFirst();
                return ResponseEntity.ok(Map.of("id", question.id(), "sessionId",
                        question.session() == null ? id : question.session().value(),
                        "questions", question.questions()));
            }
            var pending = engine.pendingQuestion(SessionId.parse(id));
            if (pending.isEmpty()) {
                return ResponseEntity.ok(Map.of("id", "", "sessionId", id, "questions", List.of()));
            }
            var question = pending.orElseThrow();
            return ResponseEntity.ok(Map.of("id", question.id(), "sessionId", id,
                    "questions", question.questions()));
        } catch (IllegalArgumentException e) {
            return badRequest(e.getMessage());
        }
    }

    @PostMapping("/session/{id}/question/{questionId}/reply")
    public ResponseEntity<Map<String, Object>> replyQuestion(@PathVariable String id,
            @PathVariable String questionId,
            @RequestBody(required = false) Map<String, Object> body) {
        ResponseEntity<Map<String, Object>> denied = requireAccess(id);
        if (denied != null) return denied;
        try {
            List<String> selected = strings(body == null ? null : body.get("selected"));
            String text = body == null ? "" : String.valueOf(body.getOrDefault("text", ""));
            boolean resolved = engine.replyQuestion(SessionId.parse(id), questionId, selected, text);
            if (!resolved) {
                return ResponseEntity.status(404).body(Map.of("message", "question not found"));
            }
            resumeAfterAnswer(SessionId.parse(id), currentPrincipal());
            return ResponseEntity.ok(Map.of("ok", true));
        } catch (IllegalArgumentException e) {
            return badRequest(e.getMessage());
        }
    }

    @GetMapping("/questions")
    public ResponseEntity<Map<String, Object>> listQuestions() {
        if (questionSource == null) return ResponseEntity.ok(Map.of("data", List.of()));
        String current = accessGuard.currentUser();
        boolean admin = accessGuard.isAdmin();
        List<Map<String, Object>> data = new ArrayList<>();
        for (WebQuestionSource.Pending pending : questionSource.listPending()) {
            if (pending.session() != null && !admin
                    && !engine.isOwner(engine.session(pending.session()).orElse(null), current)) {
                continue;
            }
            Map<String, Object> question = new LinkedHashMap<>();
            question.put("id", pending.id());
            question.put("sessionId", pending.session() == null ? null : pending.session().value());
            question.put("sessionTitle", pending.sessionTitle());
            question.put("createdAt", pending.createdAt().toString());
            List<Map<String, Object>> questions = new ArrayList<>();
            for (QuestionSource.Question item : pending.questions()) {
                Map<String, Object> dto = new LinkedHashMap<>();
                dto.put("header", item.header());
                dto.put("question", item.question());
                dto.put("multiple", item.multiple());
                List<Map<String, String>> options = new ArrayList<>();
                for (QuestionSource.Option option : item.options()) {
                    options.add(Map.of("label", option.label(), "description", option.description()));
                }
                dto.put("options", options);
                questions.add(dto);
            }
            question.put("questions", questions);
            data.add(question);
        }
        return ResponseEntity.ok(Map.of("data", data));
    }

    @GetMapping(value = "/question/{token}", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> questionByEmail(@PathVariable String token) {
        if (questionSource == null || token == null || token.isBlank()) {
            return ResponseEntity.status(404).body("Question not found");
        }
        String questionId = questionSource.findQuestionByToken(token);
        if (questionId == null) {
            return ResponseEntity.status(404).body("Question not found or expired");
        }
        WebQuestionSource.Pending pending = null;
        for (WebQuestionSource.Pending candidate : questionSource.listPending()) {
            if (questionId.equals(candidate.id())) {
                pending = candidate;
                break;
            }
        }
        if (pending == null) {
            return ResponseEntity.status(404).body("Question not found");
        }
        StringBuilder html = new StringBuilder();
        html.append("<!DOCTYPE html><html><head><meta charset='utf-8'><title>QOC Question</title>");
        html.append("<style>body{font-family:sans-serif;max-width:600px;margin:40px auto;padding:20px}");
        html.append("button{padding:8px 16px;background:#3b82f6;color:#fff;border:none;border-radius:4px;cursor:pointer;margin-top:10px}");
        html.append("textarea{width:100%;min-height:80px;margin-top:8px}</style></head><body>");
        html.append("<h2>QOC Agent Question</h2>");
        for (QuestionSource.Question question : pending.questions()) {
            html.append("<p><strong>").append(escapeHtml(question.question())).append("</strong></p>");
            if (question.options() != null && !question.options().isEmpty()) {
                for (QuestionSource.Option option : question.options()) {
                    html.append("<label style='display:block;margin:4px 0'><input type='radio' name='sel' value='")
                            .append(escapeHtml(option.label())).append("'> ")
                            .append(escapeHtml(option.label())).append(" - ")
                            .append(escapeHtml(option.description())).append("</label>");
                }
            }
            html.append("<textarea id='text' placeholder='Antwort (optional)...'></textarea>");
        }
        html.append("<br><button onclick='submit()'>Answer</button>");
        html.append("<script>async function submit(){const sel=document.querySelector('input[name=sel]:checked');")
                .append("const text=document.getElementById('text').value;const body={selected:sel?[sel.value]:[],text};")
                .append("const r=await fetch('/api/question/").append(token)
                .append("/reply',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)});")
                .append("if(r.ok){document.body.innerHTML='<h2>Answer sent!</h2><p>You can close this window.</p>';}")
                .append("else{alert('Error: '+r.status);}}</script></body></html>");
        return ResponseEntity.ok().contentType(MediaType.TEXT_HTML).body(html.toString());
    }

    @PostMapping("/question/{token}/reply")
    public ResponseEntity<Map<String, Object>> replyQuestionByEmail(@PathVariable String token,
            @RequestBody(required = false) Map<String, Object> body) {
        if (questionSource == null) return badRequest("no question source");
        List<String> selected = strings(body == null ? null : body.get("selected"));
        String text = body == null ? "" : String.valueOf(body.getOrDefault("text", ""));
        String questionId = questionSource.findQuestionByToken(token);
        String sessionId = questionSource.getSessionIdForQuestion(questionId);
        boolean resolved = questionSource.resolveByToken(token, selected, text);
        if (!resolved) {
            return ResponseEntity.status(404).body(Map.of("message", "question not found"));
        }
        if (sessionId != null && !sessionId.isBlank()) {
            try {
                resumeAfterAnswer(SessionId.parse(sessionId), currentPrincipal());
            } catch (IllegalArgumentException ignored) {
                // The answer is already stored; an invalid session id only skips resume.
            }
        }
        return ResponseEntity.ok(Map.of("ok", true));
    }

    private ResponseEntity<Map<String, Object>> requireAccess(String sessionId) {
        var denied = accessGuard.requireAccess(sessionId);
        if (denied == null) return null;
        return ResponseEntity.status(denied.getStatus())
                .body(Map.of("_tag", "Forbidden", "message", "not session owner"));
    }

    private void resumeAfterAnswer(SessionId session, de.augmentia.oc.engine.core.model.Principal principal) {
        Thread.ofVirtual().name("question-resume-" + session.value()).start(() -> {
            try {
                engine.resume(session, principal);
            } catch (IllegalStateException | IllegalArgumentException e) {
                // The question may belong to a run that is no longer paused.
            } catch (RuntimeException e) {
                java.util.logging.Logger.getLogger(QuestionController.class.getName())
                        .log(java.util.logging.Level.WARNING, "question resume failed", e);
            }
        });
    }

    private de.augmentia.oc.engine.core.model.Principal currentPrincipal() {
        de.augmentia.oc.engine.http.security.Principal principal =
                principalContext == null ? null : principalContext.get();
        if (principal == null) return de.augmentia.oc.engine.core.model.Principal.anonymous();
        return new de.augmentia.oc.engine.core.model.Principal(
                principal.id(), principal.name(), principal.roles(), principal.groups(),
                principal.claims(), principal.accessToken());
    }

    private static List<String> strings(Object value) {
        if (!(value instanceof List<?> list)) return List.of();
        List<String> result = new ArrayList<>(list.size());
        for (Object item : list) result.add(String.valueOf(item));
        return List.copyOf(result);
    }

    private static ResponseEntity<Map<String, Object>> badRequest(String message) {
        return ResponseEntity.badRequest().body(Map.of(
                "_tag", "BadRequest", "message", message == null ? "bad request" : message));
    }

    public static String escapeHtml(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}
