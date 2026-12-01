package de.augmentia.qoc.workflowrunner.registry;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;

/**
 * Descriptor for a registered node type.
 */
public record NodeDescriptor(
        String id,
        String type,
        String displayName,
        String description,
        JsonNode inputSchema,
        JsonNode outputSchema,
        JsonNode ui,
        List<String> allowedStatuses
) {
    public NodeDescriptor {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("id must not be blank");
        if (type == null) type = "";
        if (displayName == null) displayName = id;
        if (description == null) description = "";
        if (allowedStatuses == null) allowedStatuses = List.of();
        else allowedStatuses = List.copyOf(allowedStatuses);
    }
}