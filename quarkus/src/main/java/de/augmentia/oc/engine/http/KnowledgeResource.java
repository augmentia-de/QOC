package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.model.KnowledgeSource;
import de.augmentia.oc.engine.core.model.RetrievedChunk;
import de.augmentia.oc.engine.core.port.world.DocumentIngestion;
import de.augmentia.oc.engine.core.port.world.DocumentRetrieval;

import jakarta.inject.Inject;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Admin surface for the opt-in knowledge base: ingestion and retrieval.
 * Everything returns 404 {@code rag_disabled} when {@code engine.rag.enabled}
 * is false, so the default deployment exposes no new capability.
 */
@Path("/api/knowledge")
@Produces(MediaType.APPLICATION_JSON)
public class KnowledgeResource {

    @Inject
    RagSupport rag;

    @GET
    @Path("/status")
    public Response status() {
        return Response.ok(Map.of("enabled", rag.enabled())).build();
    }

    @POST
    @Path("/ingest")
    public Response ingest(Map<String, Object> body) {
        DocumentIngestion ingestion = rag.ingestion();
        if (ingestion == null) return disabled();
        Object rawUri = body == null ? null : body.get("uri");
        if (!(rawUri instanceof String uri) || uri.isBlank()) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(Map.of("error", "uri_required")).build();
        }
        Map<String, String> options = new LinkedHashMap<>();
        if (body.get("options") instanceof Map<?, ?> rawOptions) {
            rawOptions.forEach((key, value) -> options.put(String.valueOf(key), String.valueOf(value)));
        }
        try {
            String documentId = ingestion.ingest(KnowledgeSource.of(uri), options);
            return Response.ok(Map.of("documentId", documentId)).build();
        } catch (IllegalArgumentException e) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(Map.of("error", String.valueOf(e.getMessage()))).build();
        }
    }

    @GET
    @Path("/search")
    public Response search(@QueryParam("q") String query,
                           @QueryParam("topK") @DefaultValue("5") int topK) {
        DocumentRetrieval retrieval = rag.retrieval();
        if (retrieval == null) return disabled();
        if (query == null || query.isBlank()) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(Map.of("error", "q_required")).build();
        }
        List<Map<String, Object>> chunks = new ArrayList<>();
        for (RetrievedChunk chunk : retrieval.retrieve(query, topK)) {
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("id", chunk.id());
            view.put("text", chunk.text());
            view.put("source", chunk.source());
            view.put("score", chunk.score());
            view.put("metadata", chunk.metadata());
            chunks.add(view);
        }
        return Response.ok(Map.of("chunks", chunks)).build();
    }

    private static Response disabled() {
        return Response.status(Response.Status.NOT_FOUND)
                .entity(Map.of("error", "rag_disabled")).build();
    }
}
