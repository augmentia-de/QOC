package de.augmentia.qoc.host.http;

import de.augmentia.oc.engine.core.model.Message;
import de.augmentia.oc.engine.core.model.Seq;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.wiring.Stores;
import de.augmentia.qoc.host.http.dto.MessageDto;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Port of the Quarkus {@code SessionMessageResource}: message history for a
 * session, with the turn-snapped window for the chat UI.
 */
@RestController
@RequestMapping("/api")
public class SessionMessageController {

    private static final int DEFAULT_PAGE = 200;

    private final Stores stores;
    private final SessionAccess access;

    public SessionMessageController(Stores stores, SessionAccess access) {
        this.stores = stores;
        this.access = access;
    }

    @GetMapping("/session/{id}/messages")
    public ResponseEntity<Map<String, Object>> messages(@PathVariable String id,
            @RequestParam(defaultValue = "true") boolean details) {
        return messagesPage(id, null, details);
    }

    @GetMapping("/session/{id}/message")
    public ResponseEntity<Map<String, Object>> messagePage(@PathVariable String id,
            @RequestParam(defaultValue = "200") int limit,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "true") boolean details) {
        return messagesPage(id, limit > 0 ? limit : null, details);
    }

    private ResponseEntity<Map<String, Object>> messagesPage(String id, Integer limit, boolean details) {
        ResponseEntity<Map<String, Object>> denied = access.requireAccess(id);
        if (denied != null) return denied;
        SessionId session;
        try {
            session = SessionId.parse(id);
        } catch (IllegalArgumentException e) {
            return badRequest("invalid session id");
        }
        List<MessageDto> messages = stores.conversation().messages(session, Seq.zero()).stream()
                .map(message -> SessionMessageMapper.message(message, details))
                .toList();
        if (limit != null && messages.size() > limit) {
            int start = messages.size() - limit;
            // Turn-snap: extend the window back to the nearest user turn so a
            // tool call and its result are never split.
            while (start > 0 && !"UserMessage".equals(messages.get(start).type())) {
                start--;
            }
            messages = messages.subList(Math.max(0, start), messages.size());
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("data", messages);
        body.put("cursor", null);
        return ResponseEntity.ok(body);
    }

    private static ResponseEntity<Map<String, Object>> badRequest(String message) {
        return ResponseEntity.badRequest().body(Map.of(
                "_tag", "InvalidRequestError",
                "message", message == null ? "invalid request" : message));
    }
}
