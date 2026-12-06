package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.model.Fact;
import de.augmentia.oc.engine.core.model.MemoryQuery;
import de.augmentia.oc.engine.core.model.MemoryScope;
import de.augmentia.oc.engine.core.port.store.MemoryStore;

import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Operator API for curated semantic memory.
 *
 * <p>The scope is derived from the authenticated principal and the current
 * project. Memory must be enabled; otherwise the endpoints return 404.</p>
 */
@Path("/api/memory")
@Produces(MediaType.APPLICATION_JSON)
public class MemoryResource {

    @Inject
    Engine engine;

    @Inject
    SessionAccessGuard accessGuard;

    @GET
    @Path("/facts")
    public Response list(@QueryParam("entity") String entity,
                         @QueryParam("relation") String relation,
                         @QueryParam("text") String text,
                         @QueryParam("limit") Integer limit,
                         @QueryParam("includeRetired") Boolean includeRetired) {
        MemoryStore store = store();
        if (store == null) return unavailable();
        MemoryScope scope = scope();
        int effectiveLimit = limit == null || limit <= 0 ? 50 : Math.min(limit, 500);
        MemoryQuery query = new MemoryQuery(entity, relation, null, text,
                effectiveLimit, scope, Boolean.TRUE.equals(includeRetired));
        return Response.ok(Map.of(
                "scope", scope.key(),
                "data", store.query(query))).build();
    }

    @POST
    @Path("/facts")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response create(Map<String, Object> body) {
        MemoryStore store = store();
        if (store == null) return unavailable();
        try {
            Fact fact = fact(body, scope());
            store.upsert(fact);
            return Response.status(Response.Status.CREATED)
                    .entity(Map.of("data", fact)).build();
        } catch (IllegalArgumentException e) {
            return badRequest(e.getMessage());
        } catch (RuntimeException e) {
            return badRequest(e.getMessage() == null ? "cannot store fact" : e.getMessage());
        }
    }

    @POST
    @Path("/facts/{id}/retire")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response retire(@PathParam("id") String id, Map<String, Object> body) {
        MemoryStore store = store();
        if (store == null) return unavailable();
        if (id == null || id.isBlank()) return badRequest("fact id must not be blank");
        String reason = body == null || body.get("reason") == null ? "" : String.valueOf(body.get("reason"));
        String supersededBy = body == null || body.get("supersededBy") == null
                ? "" : String.valueOf(body.get("supersededBy"));
        store.retire(id, reason, supersededBy, scope());
        return Response.ok(Map.of("retired", id)).build();
    }

    @DELETE
    @Path("/retirements")
    public Response purgeRetirements(@QueryParam("before") String before) {
        MemoryStore store = store();
        if (store == null) return unavailable();
        java.time.Instant cutoff;
        try {
            cutoff = before == null || before.isBlank()
                    ? java.time.Instant.now().minus(java.time.Duration.ofDays(90))
                    : java.time.Instant.parse(before);
        } catch (java.time.format.DateTimeParseException e) {
            return badRequest("before must be an ISO-8601 instant");
        }
        int deleted = store.purgeRetirementsBefore(cutoff, scope());
        return Response.ok(Map.of("deleted", deleted, "before", cutoff.toString())).build();
    }

    @GET
    @Path("/retirements")
    public Response retirements(@QueryParam("limit") Integer limit) {
        MemoryStore store = store();
        if (store == null) return unavailable();
        MemoryScope scope = scope();
        int effectiveLimit = limit == null || limit <= 0 ? 100 : Math.min(limit, 1_000);
        return Response.ok(Map.of(
                "scope", scope.key(),
                "data", store.retirements(scope, effectiveLimit))).build();
    }

    @DELETE
    @Path("/facts")
    public Response purge(@QueryParam("confirm") boolean confirm) {
        MemoryStore store = store();
        if (store == null) return unavailable();
        if (!confirm) return badRequest("purge requires confirm=true");
        int deleted = engine.purgeMemory(scope());
        return Response.ok(Map.of("deleted", deleted)).build();
    }

    @DELETE
    @Path("/facts/{id}")
    public Response delete(@PathParam("id") String id) {
        MemoryStore store = store();
        if (store == null) return unavailable();
        if (id == null || id.isBlank()) return badRequest("fact id must not be blank");
        store.delete(id, scope());
        return Response.ok(Map.of("deleted", id)).build();
    }

    @POST
    @Path("/import-markdown")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response importMarkdown(Map<String, Object> body) {
        MemoryStore store = store();
        if (store == null) return unavailable();
        if (body == null || body.get("text") == null) return badRequest("text must not be blank");
        String text = String.valueOf(body.get("text"));
        String source = body.get("source") == null ? "api" : String.valueOf(body.get("source"));
        int tier = integer(body.get("tier"), 0);
        try {
            int imported = de.augmentia.oc.engine.runtime.memory.MemoryImporter
                    .importMarkdown(store, scope(), text, source, tier);
            return Response.ok(Map.of("imported", imported)).build();
        } catch (RuntimeException e) {
            return badRequest(e.getMessage() == null ? "cannot import markdown" : e.getMessage());
        }
    }

    @POST
    @Path("/extract")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response extract(Map<String, Object> body) {
        MemoryStore store = store();
        if (store == null) return unavailable();
        if (body == null || body.get("text") == null) return badRequest("text must not be blank");
        String text = String.valueOf(body.get("text"));
        String source = body.get("source") == null ? "api" : String.valueOf(body.get("source"));
        int tier = integer(body.get("tier"), 0);
        try {
            int extracted;
            if (tier <= 0) {
                extracted = de.augmentia.oc.engine.runtime.memory.ExtractionService
                        .extractAndStore(store, scope(), text, source, 0);
            } else {
                String prompt = "Extract durable long-term facts from the text below. "
                        + "Return only lines in the form '- entity: relation = value'. "
                        + "Do not invent facts.\n\n" + text;
                String generated = engine.generateText(prompt);
                var facts = de.augmentia.oc.engine.runtime.memory.MemoryImporter
                        .parse(generated, scope(), source + "#llm", tier);
                for (Fact fact : facts) store.upsert(fact);
                de.augmentia.oc.engine.runtime.memory.MemoryConsolidator
                        .consolidate(store, scope());
                extracted = facts.size();
            }
            return Response.ok(Map.of("extracted", extracted)).build();
        } catch (RuntimeException e) {
            return badRequest(e.getMessage() == null ? "cannot extract memory" : e.getMessage());
        }
    }

    @POST
    @Path("/consolidate")
    public Response consolidate() {
        MemoryStore store = store();
        if (store == null) return unavailable();
        var report = de.augmentia.oc.engine.runtime.memory.MemoryConsolidator
                .consolidate(store, scope());
        return Response.ok(report).build();
    }

    @GET
    @Path("/diff")
    public Response diff(@QueryParam("since") String since) {
        MemoryStore store = store();
        if (store == null) return unavailable();
        java.time.Instant cutoff;
        try {
            cutoff = since == null || since.isBlank()
                    ? java.time.Instant.now().minus(java.time.Duration.ofHours(24))
                    : java.time.Instant.parse(since);
        } catch (java.time.format.DateTimeParseException e) {
            return badRequest("since must be an ISO-8601 instant");
        }
        return Response.ok(store.diff(cutoff, scope())).build();
    }

    @GET
    @Path("/export")
    public Response export() {
        MemoryStore store = store();
        if (store == null) return unavailable();
        MemoryScope scope = scope();
        List<Fact> facts = store.query(new MemoryQuery(
                null, null, null, null, Integer.MAX_VALUE, scope, true));
        return Response.ok(Map.of(
                "schema", "qoc.memory.export/v1",
                "scope", scope.key(),
                "data", facts)).build();
    }

    @POST
    @Path("/import")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response importFacts(List<Map<String, Object>> facts) {
        MemoryStore store = store();
        if (store == null) return unavailable();
        if (facts == null || facts.isEmpty()) return badRequest("facts must not be empty");
        MemoryScope scope = scope();
        List<Fact> imported = new ArrayList<>();
        try {
            for (Map<String, Object> body : facts) imported.add(fact(body, scope));
            for (Fact fact : imported) store.upsert(fact);
            de.augmentia.oc.engine.runtime.memory.MemoryConsolidator.consolidate(store, scope());
        } catch (IllegalArgumentException e) {
            return badRequest(e.getMessage());
        } catch (RuntimeException e) {
            return badRequest(e.getMessage() == null ? "cannot import facts" : e.getMessage());
        }
        return Response.ok(Map.of("imported", imported.size(), "data", imported)).build();
    }

    private MemoryStore store() {
        return engine.isMemoryEnabled() ? engine.memoryStore() : null;
    }

    private MemoryScope scope() {
        String user = accessGuard == null ? null : accessGuard.currentUser();
        String owner = user == null ? "" : user;
        return MemoryScope.workspace(
                java.nio.file.Path.of(engine.config().workspace()), owner);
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
                String tag = String.valueOf(item).trim().toLowerCase(java.util.Locale.ROOT);
                if (!tag.isEmpty() && !result.contains(tag)) result.add(tag);
            }
        } else {
            String tag = String.valueOf(raw).trim().toLowerCase(java.util.Locale.ROOT);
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

    private static Response unavailable() {
        return Response.status(Response.Status.NOT_FOUND)
                .entity(Map.of("_tag", "NotFound", "message", "memory is not enabled"))
                .build();
    }

    private static Response badRequest(String message) {
        return Response.status(Response.Status.BAD_REQUEST)
                .entity(Map.of("_tag", "BadRequest", "message", message == null ? "bad request" : message))
                .build();
    }
}
