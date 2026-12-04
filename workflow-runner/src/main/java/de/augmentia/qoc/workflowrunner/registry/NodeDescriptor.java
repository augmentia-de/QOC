package de.augmentia.qoc.workflowrunner.registry;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Descriptor for a registered node type.
 *
 * <p>A descriptor decouples the public node type ID from the handler that
 * executes it. {@link #handler} names an existing handler; it is never a class
 * name and never loaded from an external JAR. This is what allows a workflow
 * configuration to define a preset such as {@code node_rest_payment_authorize}
 * that is executed by the generic {@code rest_call} handler.</p>
 *
 * @param id              canonical node type ID (unique, never blank)
 * @param type            free-form category label (e.g. {@code deterministic})
 * @param displayName     human-readable name; defaults to {@link #id}
 * @param description     short description
 * @param inputSchema     JSON schema for the effective node arguments
 * @param outputSchema    JSON schema for the node output
 * @param ui              UI metadata (icon, category, ports, fields)
 * @param allowedStatuses status values a node may emit
 * @param handler         existing handler ID; defaults to {@link #id}
 * @param defaults        defaults merged with the workflow instance values
 * @param aliases         additional aliases for this canonical ID
 * @param version         descriptor version, defaults to 1
 * @param enabled         whether the type is offered/validated
 * @param deprecated      whether the type is deprecated (still usable)
 */
public record NodeDescriptor(
        String id,
        String type,
        String displayName,
        String description,
        JsonNode inputSchema,
        JsonNode outputSchema,
        JsonNode ui,
        List<String> allowedStatuses,
        String handler,
        Map<String, Object> defaults,
        List<String> aliases,
        int version,
        boolean enabled,
        boolean deprecated
) {

    public NodeDescriptor {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("id must not be blank");
        if (type == null) type = "";
        if (displayName == null) displayName = id;
        if (description == null) description = "";
        if (allowedStatuses == null) allowedStatuses = List.of();
        else allowedStatuses = List.copyOf(allowedStatuses);
        if (handler == null || handler.isBlank()) handler = id;
        if (defaults == null) {
            defaults = Map.of();
        } else {
            // Keep the parsed map order for deterministic UI/test output.
            defaults = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(defaults));
        }
        if (aliases == null) aliases = List.of();
        else aliases = List.copyOf(aliases);
        if (version <= 0) version = 1;
    }

    /** Backwards-compatible constructor for callers that only know the original fields. */
    public NodeDescriptor(String id, String type, String displayName, String description,
                          JsonNode inputSchema, JsonNode outputSchema, JsonNode ui,
                          List<String> allowedStatuses) {
        this(id, type, displayName, description, inputSchema, outputSchema, ui,
                allowedStatuses, null, Map.of(), List.of(), 1, true, false);
    }

    /** The handler that must exist in the dispatcher's handler map. */
    public String effectiveHandler() {
        return handler == null || handler.isBlank() ? id : handler;
    }
}
