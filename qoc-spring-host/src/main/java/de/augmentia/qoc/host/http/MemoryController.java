package de.augmentia.qoc.host.http;

import de.augmentia.oc.engine.core.model.Fact;
import de.augmentia.oc.engine.core.model.MemoryQuery;
import de.augmentia.oc.engine.core.model.MemoryScope;
import de.augmentia.oc.engine.core.port.store.MemoryStore;
import de.augmentia.oc.engine.http.Engine;
import de.augmentia.oc.engine.http.SessionAccessGuard;
import de.augmentia.oc.engine.runtime.memory.ExtractionService;
import de.augmentia.oc.engine.runtime.memory.MemoryConsolidator;
import de.augmentia.oc.engine.runtime.memory.MemoryImporter;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Native port of the Quarkus {@code MemoryResource}: operator API for curated
 * semantic memory. The scope is derived from the principal and the workspace;
 * when memory is disabled every endpoint answers 404.
 */
@RestController
@RequestMapping("/api/memory")
public class MemoryController {

    private final Engine engine;
    private final SessionAccessGuard accessGuard;

    public MemoryController(Engine engine, SessionAccessGuard accessGuard) {
        this.engine = engine;
        this.accessGuard = accessGuard;
    }

    @GetMapping("/facts")
    public ResponseEntity<Object> list(@RequestParam(required = false) String entity,
            @RequestParam(required = false) String relation,
            @RequestParam(required = false) String text,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) Boolean includeRetired) {
        MemoryStore store = store();
        if (store == null) return unavailable();
        MemoryScope scope = scope();
        int effectiveLimit = limit == null || limit <= 0 ? 50 : Math.min(limit, 500);
        MemoryQuery query = new MemoryQuery(entity, relation, null, text,
                effectiveLimit, scope, Boolean.TRUE.equals(includeRetired));
        return ResponseEntity.ok(Map.of("scope", scope.key(), "data", store.query(query)));
    }

    @PostMapping("/facts")
    public ResponseEntity<Object> create(@RequestBody(required = false) Map<String, Object> body) {
        MemoryStore store = store();
        if (store == null) return unavailable();
        try {
            Fact fact = fact(body, scope());
            store.upsert(fact);
            return ResponseEntity.status(201).body(Map.of("data", fact));
        } catch (IllegalArgumentException e) {
            return badRequest(e.getMessage());
        } catch (RuntimeException e) {
            return badRequest(e.getMessage() == null ? "cannot store fact" : e.getMessage());
        }
    }

    @PostMapping("/facts/{id}/retire")
    public ResponseEntity<Object> retire(@PathVariable String id,
            @RequestBody(required = false) Map<String, Object> body) {
        MemoryStore store = store();
        if (store == null) return unavailable();
        if (id == null || id.isBlank()) return badRequest("fact id must not be blank");
        String reason = body == null || body.get("reason") == null ? "" : String.valueOf(body.get("reason"));
        String supersededBy = body == null || body.get("supersededBy") == null
                ? "" : String.valueOf(body.get("supersededBy"));
        store.retire(id, reason, supersededBy, scope());
        return ResponseEntity.ok(Map.of("retired", id));
    }

    @DeleteMapping("/retirements")
    public ResponseEntity<Object> purgeRetirements(@RequestParam(required = false) String before) {
        MemoryStore store = store();
        if (store == null) return unavailable();
        Instant cutoff;
        try {
            cutoff = before == null || before.isBlank()
                    ? Instant.now().minus(Duration.ofDays(90)) : Instant.parse(before);
        } catch (DateTimeParseException e) {
            return badRequest("before must be an ISO-8601 instant");
        }
        int deleted = store.purgeRetirementsBefore(cutoff, scope());
        return ResponseEntity.ok(Map.of("deleted", deleted, "before", cutoff.toString()));
    }

    @GetMapping("/retirements")
    public ResponseEntity<Object> retirements(@RequestParam(required = false) Integer limit) {
        MemoryStore store = store();
        if (store == null) return unavailable();
        MemoryScope scope = scope();
        int effectiveLimit = limit == null || limit <= 0 ? 100 : Math.min(limit, 1_000);
        return ResponseEntity.ok(Map.of("scope", scope.key(),
                "data", store.retirements(scope, effectiveLimit)));
    }

    @DeleteMapping("/facts")
    public ResponseEntity<Object> purge(@RequestParam(defaultValue = "false") boolean confirm) {
        MemoryStore store = store();
        if (store == null) return unavailable();
        if (!confirm) return badRequest("purge requires confirm=true");
        int deleted = engine.purgeMemory(scope());
        return ResponseEntity.ok(Map.of("deleted", deleted));
    }

    @DeleteMapping("/facts/{id}")
    public ResponseEntity<Object> delete(@PathVariable String id) {
        MemoryStore store = store();
        if (store == null) return unavailable();
        if (id == null || id.isBlank()) return badRequest("fact id must not be blank");
        store.delete(id, scope());
        return ResponseEntity.ok(Map.of("deleted", id));
    }

    @PostMapping("/import-markdown")
    public ResponseEntity<Object> importMarkdown(@RequestBody(required = false) Map<String, Object> body) {
        MemoryStore store = store();
        if (store == null) return unavailable();
        if (body == null || body.get("text") == null) return badRequest("text must not be blank");
        String text = String.valueOf(body.get("text"));
        String source = body.get("source") == null ? "api" : String.valueOf(body.get("source"));
        int tier = integer(body.get("tier"), 0);
        try {
            int imported = MemoryImporter.importMarkdown(store, scope(), text, source, tier);
            return ResponseEntity.ok(Map.of("imported", imported));
        } catch (RuntimeException e) {
            return badRequest(e.getMessage() == null ? "cannot import markdown" : e.getMessage());
        }
    }

    @PostMapping("/extract")
    public ResponseEntity<Object> extract(@RequestBody(required = false) Map<String, Object> body) {
        MemoryStore store = store();
        if (store == null) return unavailable();
        if (body == null || body.get("text") == null) return badRequest("text must not be blank");
        String text = String.valueOf(body.get("text"));
        String source = body.get("source") == null ? "api" : String.valueOf(body.get("source"));
        int tier = integer(body.get("tier"), 0);
        try {
            int extracted;
            if (tier <= 0) {
                extracted = ExtractionService.extractAndStore(store, scope(), text, source, 0);
            } else {
                String prompt = "Extract durable long-term facts from the text below. "
                        + "Return only lines in the form '- entity: relation = value'. "
                        + "Do not invent facts.\n\n" + text;
                String generated = engine.generateText(prompt);
                var facts = MemoryImporter.parse(generated, scope(), source + "#llm", tier);
                for (Fact fact : facts) store.upsert(fact);
                MemoryConsolidator.consolidate(store, scope());
                extracted = facts.size();
            }
            return ResponseEntity.ok(Map.of("extracted", extracted));
        } catch (RuntimeException e) {
            return badRequest(e.getMessage() == null ? "cannot extract memory" : e.getMessage());
        }
    }

    @PostMapping("/consolidate")
    public ResponseEntity<Object> consolidate() {
        MemoryStore store = store();
        if (store == null) return unavailable();
        return ResponseEntity.ok(MemoryConsolidator.consolidate(store, scope()));
    }

    @GetMapping("/diff")
    public ResponseEntity<Object> diff(@RequestParam(required = false) String since) {
        MemoryStore store = store();
        if (store == null) return unavailable();
        Instant cutoff;
        try {
            cutoff = since == null || since.isBlank()
                    ? Instant.now().minus(Duration.ofHours(24)) : Instant.parse(since);
        } catch (DateTimeParseException e) {
            return badRequest("since must be an ISO-8601 instant");
        }
        return ResponseEntity.ok(store.diff(cutoff, scope()));
    }

    @GetMapping("/export")
    public ResponseEntity<Object> export() {
        MemoryStore store = store();
        if (store == null) return unavailable();
        MemoryScope scope = scope();
        List<Fact> facts = store.query(new MemoryQuery(null, null, null, null,
                Integer.MAX_VALUE, scope, true));
        return ResponseEntity.ok(Map.of(
                "schema", "qoc.memory.export/v1",
                "scope", scope.key(),
                "data", facts));
    }

    @PostMapping("/import")
    public ResponseEntity<Object> importFacts(@RequestBody(required = false) List<Map<String, Object>> facts) {
        MemoryStore store = store();
        if (store == null) return unavailable();
        if (facts == null || facts.isEmpty()) return badRequest("facts must not be empty");
        MemoryScope scope = scope();
        List<Fact> imported = new ArrayList<>();
        try {
            for (Map<String, Object> body : facts) imported.add(fact(body, scope));
            for (Fact fact : imported) store.upsert(fact);
            MemoryConsolidator.consolidate(store, scope);
        } catch (IllegalArgumentException e) {
            return badRequest(e.getMessage());
        } catch (RuntimeException e) {
            return badRequest(e.getMessage() == null ? "cannot import facts" : e.getMessage());
        }
        return ResponseEntity.ok(Map.of("imported", imported.size(), "data", imported));
    }

    private MemoryStore store() {
        return engine.isMemoryEnabled() ? engine.memoryStore() : null;
    }

    private MemoryScope scope() {
        String user = accessGuard == null ? null : accessGuard.currentUser();
        return MemoryScope.workspace(java.nio.file.Path.of(engine.config().workspace()),
                user == null ? "" : user);
    }

    private static Fact fact(Map<String, Object> body, MemoryScope scope) {
        if (body == null) throw new IllegalArgumentException("fact body must not be null");
        String entity = required(body.get("entity"), "entity", 200);
        String relation = required(body.get("relation"), "relation", 120);
        Object value = body.get("value");
        if (value == null || String.valueOf(value).isBlank()) {
            throw new IllegalArgumentException("value must not be blank");
        }
        List<String> provenance = provenance(body.get("provenance"));
        List<String> tags = tags(body.get("tags"));
        double confidence = number(body.get("confidence"), 1.0);
        if (confidence < 0 || confidence > 1) {
            throw new IllegalArgumentException("confidence must be between 0 and 1");
        }
        int tier = integer(body.get("tier"), 0);
        if (tier < 0) throw new IllegalArgumentException("tier must not be negative");
        Instant now = Instant.now();
        String factId = "fact_" + UUID.nameUUIDFromBytes(
                (entity + "|" + relation + "|" + value).getBytes(StandardCharsets.UTF_8))
                .toString().replace("-", "");
        return new Fact(factId, entity, relation, value, now, now, null,
                provenance, confidence, tier, scope == null ? MemoryScope.global() : scope, tags);
    }

    private static String required(Object raw, String field, int maxLength) {
        if (raw == null) throw new IllegalArgumentException("missing field: " + field);
        String value = String.valueOf(raw).trim();
        if (value.isEmpty()) throw new IllegalArgumentException(field + " must not be blank");
        if (value.length() > maxLength) throw new IllegalArgumentException(field + " is too long");
        return value;
    }

    private static List<String> provenance(Object raw) {
        if (raw == null) return List.of();
        List<String> result = new ArrayList<>();
        if (raw instanceof List<?> list) {
            for (Object item : list) {
                if (item == null) continue;
                String text = String.valueOf(item).trim();
                if (!text.isEmpty()) result.add(text);
            }
        } else {
            String text = String.valueOf(raw).trim();
            if (!text.isEmpty()) result.add(text);
        }
        return List.copyOf(result);
    }

    private static List<String> tags(Object raw) {
        if (raw == null) return List.of();
        List<String> result = new ArrayList<>();
        if (raw instanceof List<?> list) {
            for (Object item : list) {
                if (item == null) continue;
                String tag = String.valueOf(item).trim().toLowerCase(Locale.ROOT);
                if (!tag.isEmpty() && !result.contains(tag)) result.add(tag);
            }
        } else {
            String tag = String.valueOf(raw).trim().toLowerCase(Locale.ROOT);
            if (!tag.isEmpty()) result.add(tag);
        }
        return List.copyOf(result);
    }

    private static double number(Object raw, double fallback) {
        if (raw == null) return fallback;
        if (!(raw instanceof Number number)) throw new IllegalArgumentException("confidence must be a number");
        return number.doubleValue();
    }

    private static int integer(Object raw, int fallback) {
        if (raw == null) return fallback;
        if (!(raw instanceof Number number)) throw new IllegalArgumentException("tier must be an integer");
        int value = number.intValue();
        if (number.doubleValue() != value) throw new IllegalArgumentException("tier must be an integer");
        return value;
    }

    private static ResponseEntity<Object> unavailable() {
        return ResponseEntity.status(404).body(Map.of(
                "_tag", "NotFound", "message", "memory is not enabled"));
    }

    private static ResponseEntity<Object> badRequest(String message) {
        return ResponseEntity.badRequest().body(Map.of(
                "_tag", "BadRequest", "message", message == null ? "bad request" : message));
    }
}
