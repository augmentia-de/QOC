package de.augmentia.qoc.plugin.api;

/**
 * UI contribution for a plugin (P0.5).
 */
public record UiContribution(
        String nodeType,
        String componentModule,
        String configSchema
) {
    public UiContribution {
        if (nodeType == null || nodeType.isBlank()) throw new IllegalArgumentException("nodeType must not be blank");
        if (componentModule == null) componentModule = "";
        if (configSchema == null) configSchema = "";
    }
}
