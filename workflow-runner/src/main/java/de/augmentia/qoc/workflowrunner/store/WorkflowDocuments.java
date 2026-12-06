package de.augmentia.qoc.workflowrunner.store;

import de.augmentia.qoc.workflowrunner.model.WorkflowDocument;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.registry.NodeTypeCatalog;
import de.augmentia.qoc.workflowrunner.validation.GraphCompiler;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Codec and validation for the portable {@link WorkflowDocument}. */
public final class WorkflowDocuments {

    private WorkflowDocuments() {
    }

    public static WorkflowDocument create(WorkflowDefinition workflow) {
        return new WorkflowDocument(WorkflowDocument.FORMAT, WorkflowDocument.SCHEMA_VERSION,
                Instant.now().toString(), WorkflowJson.contentHash(workflow), workflow, Map.of());
    }

    public static WorkflowDocument withExtensions(WorkflowDocument document, Map<String, Object> extensions) {
        return new WorkflowDocument(document.format(), document.schemaVersion(), document.exportedAt(),
                document.contentHash(), document.workflow(), extensions);
    }

    public static String write(WorkflowDocument document) {
        try {
            return WorkflowJson.mapper().writeValueAsString(document);
        } catch (Exception e) {
            throw new IllegalArgumentException("cannot serialize workflow document", e);
        }
    }

    public static WorkflowDocument read(String json) {
        try {
            return WorkflowJson.mapper().readValue(json, WorkflowDocument.class);
        } catch (Exception e) {
            throw new IllegalArgumentException("cannot deserialize workflow document", e);
        }
    }

    public static WorkflowDocument readAndValidate(String json) {
        WorkflowDocument document = read(json);
        List<String> errors = validate(document);
        if (!errors.isEmpty()) {
            throw new IllegalArgumentException("invalid workflow document: " + String.join("; ", errors));
        }
        return document;
    }

    public static List<String> validate(WorkflowDocument document) {
        return validate(document, null);
    }

    /** Validation against an explicit host catalog snapshot. */
    public static List<String> validate(WorkflowDocument document, NodeTypeCatalog catalog) {
        java.util.ArrayList<String> errors = new java.util.ArrayList<>();
        if (document == null) return List.of("document is null");
        if (!WorkflowDocument.FORMAT.equals(document.format())) {
            errors.add("unsupported format: " + document.format());
        }
        if (document.schemaVersion() != WorkflowDocument.SCHEMA_VERSION) {
            errors.add("unsupported schemaVersion: " + document.schemaVersion());
        }
        WorkflowDefinition workflow = document.workflow();
        Set<String> agentIds = workflow.agents().stream()
                .map(WorkflowDefinition.Agent::id)
                .collect(Collectors.toCollection(java.util.LinkedHashSet::new));
        GraphCompiler.ValidationResult result = GraphCompiler.validateForExecution(workflow, agentIds, catalog);
        if (!result.valid()) errors.addAll(result.errors());
        if (!document.contentHash().isBlank()
                && !document.contentHash().equals(WorkflowJson.contentHash(workflow))) {
            errors.add("contentHash does not match the workflow payload");
        }
        return List.copyOf(errors);
    }

    public static Map<String, Object> extensionBag(Map<String, Object> values) {
        return values == null ? Map.of() : java.util.Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }
}
