package de.augmentia.qoc.host.http;

import de.augmentia.oc.engine.core.json.JsonSchema;
import de.augmentia.oc.engine.core.json.JsonValues;
import de.augmentia.oc.engine.core.json.Result;
import de.augmentia.oc.engine.core.json.Schema;
import de.augmentia.qoc.workflowrunner.schema.JavaRecordToJsonSchema;
import de.augmentia.qoc.workflowrunner.schema.JavaSourceToJsonSchema;
import de.augmentia.qoc.workflowrunner.schema.OpenApiToJsonSchema;
import de.augmentia.qoc.workflowrunner.schema.YamlToJsonSchema;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * Native port of the Quarkus {@code SchemaResource}: JSON schema conversion
 * from Java classes/sources, OpenAPI and YAML, plus the engine schema
 * validation.
 */
@RestController
@RequestMapping("/api/schema")
public class SchemaController {

    @PostMapping("/from-class")
    public ResponseEntity<Map<String, Object>> fromClass(@RequestBody(required = false) Map<String, Object> request) {
        String className = request == null ? null : String.valueOf(request.get("className"));
        if (className == null || className.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "className required"));
        }
        try {
            Class<?> type = Class.forName(className.trim());
            return ResponseEntity.ok(Map.of("schema", JavaRecordToJsonSchema.fromClass(type)));
        } catch (ClassNotFoundException e) {
            return ResponseEntity.status(404).body(Map.of("error", "class not found: " + className));
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(Map.of("error", String.valueOf(e.getMessage())));
        }
    }

    @PostMapping("/from-openapi")
    public ResponseEntity<Map<String, Object>> fromOpenApi(@RequestBody(required = false) Map<String, Object> request) {
        String spec = request == null ? null : String.valueOf(request.get("spec"));
        String name = request == null ? null : String.valueOf(request.get("schemaName"));
        if (spec == null || spec.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "spec required"));
        }
        try {
            if (name == null || name.isBlank() || "null".equals(name)) {
                List<String> names = OpenApiToJsonSchema.listSchemas(spec);
                return ResponseEntity.ok(Map.of("schemas", names));
            }
            return ResponseEntity.ok(Map.of("schema", OpenApiToJsonSchema.fromSpec(spec, name)));
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(Map.of("error", String.valueOf(e.getMessage())));
        }
    }

    @PostMapping("/from-java")
    public ResponseEntity<Map<String, Object>> fromJava(@RequestBody(required = false) Map<String, Object> request) {
        String source = request == null ? null : String.valueOf(request.get("source"));
        if (source == null || source.isBlank() || "null".equals(source)) {
            return ResponseEntity.badRequest().body(Map.of("error", "source required"));
        }
        if (source.length() > 50_000) {
            return ResponseEntity.badRequest().body(Map.of("error", "source too large (max 50 KB)"));
        }
        try {
            Map<String, Object> schema = JavaSourceToJsonSchema.fromSource(source);
            String className = JavaSourceToJsonSchema.extractClassName(source);
            return ResponseEntity.ok(Map.of("schema", schema,
                    "className", className == null ? "" : className));
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(Map.of("error", String.valueOf(e.getMessage())));
        }
    }

    @PostMapping("/from-yaml")
    public ResponseEntity<Map<String, Object>> fromYaml(@RequestBody(required = false) Map<String, Object> request) {
        String yaml = request == null ? null : String.valueOf(request.get("yaml"));
        String schemaName = request == null ? null : String.valueOf(request.get("schemaName"));
        if (yaml == null || yaml.isBlank() || "null".equals(yaml)) {
            return ResponseEntity.badRequest().body(Map.of("error", "yaml required"));
        }
        if (yaml.length() > 50_000) {
            return ResponseEntity.badRequest().body(Map.of("error", "yaml too large (max 50 KB)"));
        }
        try {
            return ResponseEntity.ok(YamlToJsonSchema.fromYaml(yaml, schemaName));
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(Map.of("error", String.valueOf(e.getMessage())));
        }
    }

    @PostMapping("/validate")
    public ResponseEntity<Map<String, Object>> validate(@RequestBody(required = false) Map<String, Object> request) {
        Object schemaObject = request == null ? null : request.get("schema");
        if (schemaObject == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "schema required"));
        }
        try {
            Result<Schema> parsed = JsonSchema.parse(JsonValues.fromJava(schemaObject));
            if (parsed instanceof Result.Err<Schema> error) {
                return ResponseEntity.ok(Map.of("valid", false,
                        "path", error.error().path(), "message", error.error().message()));
            }
            return ResponseEntity.ok(Map.of("valid", true));
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(Map.of("valid", false,
                    "error", String.valueOf(e.getMessage())));
        }
    }
}
