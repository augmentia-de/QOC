package de.augmentia.qoc.host.http;

import com.fasterxml.jackson.databind.ObjectMapper;
import de.augmentia.oc.engine.http.NodeTypeCatalogService;
import de.augmentia.qoc.workflowrunner.registry.NodeDescriptor;
import de.augmentia.qoc.workflowrunner.registry.NodeTypeCatalog;
import de.augmentia.qoc.workflowrunner.validation.GraphCompiler;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Native port of the Quarkus {@code NodeTypesResource}: registered node-type
 * descriptors and a runtime reload from {@code qoc-config}.
 */
@RestController
@RequestMapping("/api")
public class NodeTypesController {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final NodeTypeCatalogService catalogService;

    public NodeTypesController(NodeTypeCatalogService catalogService) {
        this.catalogService = catalogService;
    }

    @GetMapping("/node-types")
    public ResponseEntity<Map<String, Object>> nodeTypes() {
        NodeTypeCatalog catalog = catalogService.current();
        List<Map<String, Object>> out = new ArrayList<>();
        for (NodeDescriptor descriptor : catalog.descriptors()) {
            out.add(toMap(descriptor));
        }
        for (String id : GraphCompiler.validNodeTypes(catalog)) {
            boolean present = out.stream().anyMatch(map -> id.equals(map.get("id")));
            if (!present) {
                Map<String, Object> map = new LinkedHashMap<>();
                map.put("id", id);
                map.put("type", "built-in");
                map.put("displayName", id);
                map.put("description", "");
                map.put("allowedStatuses", List.of());
                map.put("inputSchema", null);
                map.put("outputSchema", null);
                map.put("ui", null);
                map.put("handler", id);
                map.put("defaults", Map.of());
                map.put("aliases", List.of());
                map.put("version", 1);
                map.put("enabled", true);
                map.put("deprecated", false);
                out.add(map);
            }
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("data", out);
        body.put("warnings", catalogService.warnings());
        body.put("nodeTypes", catalog.size());
        body.put("aliases", catalog.aliasMap().size());
        return ResponseEntity.ok(body);
    }

    @PostMapping("/node-types/reload")
    public ResponseEntity<Map<String, Object>> reload(@RequestParam(required = false) String mode) {
        boolean strict = mode == null || mode.isBlank() || "strict".equalsIgnoreCase(mode);
        NodeTypeCatalogService.ReloadResult result = catalogService.reload(strict);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("reloaded", result.reloaded());
        body.put("nodeTypes", result.nodeTypes());
        body.put("aliases", result.aliases());
        body.put("warnings", result.warnings());
        body.put("conflicts", result.conflicts());
        return result.reloaded()
                ? ResponseEntity.ok(body)
                : ResponseEntity.status(409).body(body);
    }

    private static Map<String, Object> toMap(NodeDescriptor descriptor) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", descriptor.id());
        map.put("type", descriptor.type());
        map.put("displayName", descriptor.displayName());
        map.put("description", descriptor.description());
        map.put("allowedStatuses", descriptor.allowedStatuses());
        map.put("inputSchema", nodeToObject(descriptor.inputSchema()));
        map.put("outputSchema", nodeToObject(descriptor.outputSchema()));
        map.put("ui", nodeToObject(descriptor.ui()));
        map.put("handler", descriptor.effectiveHandler());
        map.put("defaults", descriptor.defaults());
        map.put("aliases", descriptor.aliases());
        map.put("version", descriptor.version());
        map.put("enabled", descriptor.enabled());
        map.put("deprecated", descriptor.deprecated());
        return map;
    }

    private static Object nodeToObject(com.fasterxml.jackson.databind.JsonNode node) {
        if (node == null || node.isNull()) return null;
        try {
            return MAPPER.treeToValue(node, Object.class);
        } catch (Exception e) {
            return node.toString();
        }
    }
}
