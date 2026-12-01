package de.augmentia.oc.engine.http;

import com.fasterxml.jackson.databind.ObjectMapper;

import de.augmentia.qoc.workflowrunner.registry.NodeDescriptor;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;
import de.augmentia.qoc.workflowrunner.validation.GraphCompiler;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Exposes registered node-type descriptors (P0.3).
 */
@Path("/api")
@Produces(MediaType.APPLICATION_JSON)
public class NodeTypesResource {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @GET
    @Path("/node-types")
    public Response nodeTypes() {
        List<Map<String, Object>> out = new ArrayList<>();
        NodeRegistry reg = GraphCompiler.nodeRegistry();
        if (reg != null) {
            for (NodeDescriptor d : reg.descriptors()) {
                out.add(toMap(d));
            }
        }
        for (String id : GraphCompiler.validNodeTypes()) {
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
                out.add(m);
            }
        }
        return Response.ok(Map.of("data", out)).build();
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
