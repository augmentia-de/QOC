package de.augmentia.oc.engine.http;

import com.fasterxml.jackson.databind.ObjectMapper;

import de.augmentia.qoc.workflowrunner.registry.NodeDescriptor;
import de.augmentia.qoc.workflowrunner.registry.NodeTypeCatalog;
import de.augmentia.qoc.workflowrunner.validation.GraphCompiler;

import jakarta.inject.Inject;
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
 * Exposes registered node-type descriptors and reloads them at runtime.
 *
 * <p>The catalog is data, not code: new node types are descriptor entries in
 * {@code qoc-config/registries/node_types/*.yaml}. No JAR is loaded.</p>
 */
@Path("/api")
@Produces(MediaType.APPLICATION_JSON)
public class NodeTypesResource {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Inject
    NodeTypeCatalogService catalogService;

    @GET
    @Path("/node-types")
    public Response nodeTypes() {
        NodeTypeCatalog catalog = catalogService.current();
        List<Map<String, Object>> out = new ArrayList<>();
        for (NodeDescriptor d : catalog.descriptors()) {
            out.add(toMap(d));
        }
        for (String id : GraphCompiler.validNodeTypes(catalog)) {
            boolean present = out.stream().anyMatch(m -> id.equals(m.get("id")));
            if (!present) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", id);
                m.put("type", "built-in");
                m.put("displayName", id);
                m.put("description", "");
                m.put("allowedStatuses", List.of());
                m.put("inputSchema", null);
                m.put("outputSchema", null);
                m.put("ui", null);
                m.put("handler", id);
                m.put("defaults", Map.of());
                m.put("aliases", List.of());
                m.put("version", 1);
                m.put("enabled", true);
                m.put("deprecated", false);
                out.add(m);
            }
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("data", out);
        body.put("warnings", catalogService.warnings());
        body.put("nodeTypes", catalog.size());
        body.put("aliases", catalog.aliasMap().size());
        return Response.ok(body).build();
    }

    /**
     * Reloads descriptors from {@code qoc-config}. Default mode is strict:
     * removing a type that a stored workflow still uses rejects the reload.
     * {@code ?mode=warn} installs the new catalog and reports the conflicts.
     */
    @POST
    @Path("/node-types/reload")
    public Response reload(@QueryParam("mode") String mode) {
        boolean strict = mode == null || mode.isBlank() || "strict".equalsIgnoreCase(mode);
        NodeTypeCatalogService.ReloadResult result = catalogService.reload(strict);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("reloaded", result.reloaded());
        body.put("nodeTypes", result.nodeTypes());
        body.put("aliases", result.aliases());
        body.put("warnings", result.warnings());
        body.put("conflicts", result.conflicts());
        return Response.status(result.reloaded() ? Response.Status.OK : Response.Status.CONFLICT)
                .entity(body).build();
    }

    private static Map<String, Object> toMap(NodeDescriptor d) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", d.id());
        m.put("type", d.type());
        m.put("displayName", d.displayName());
        m.put("description", d.description());
        m.put("allowedStatuses", d.allowedStatuses());
        m.put("inputSchema", nodeToObject(d.inputSchema()));
        m.put("outputSchema", nodeToObject(d.outputSchema()));
        m.put("ui", nodeToObject(d.ui()));
        m.put("handler", d.effectiveHandler());
        m.put("defaults", d.defaults());
        m.put("aliases", d.aliases());
        m.put("version", d.version());
        m.put("enabled", d.enabled());
        m.put("deprecated", d.deprecated());
        return m;
    }

    private static Object nodeToObject(com.fasterxml.jackson.databind.JsonNode n) {
        if (n == null || n.isNull()) return null;
        try {
            return MAPPER.treeToValue(n, Object.class);
        } catch (Exception e) {
            return n.toString();
        }
    }
}
