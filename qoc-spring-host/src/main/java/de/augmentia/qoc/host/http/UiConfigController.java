package de.augmentia.qoc.host.http;

import de.augmentia.qoc.host.config.QocProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Port of the Quarkus {@code UiConfigResource}: serves
 * {@code window.QOC_AUTH = {...}} as {@code /config.js}.
 *
 * <p>OIDC values come from environment variables (the UI is OIDC-free by
 * default), feature flags from {@code qoc.*} configuration.</p>
 */
@RestController
public class UiConfigController {

    private final QocProperties properties;
    private final String defaultAgent;

    public UiConfigController(QocProperties properties,
            @Value("${engine.default-agent:build}") String defaultAgent) {
        this.properties = properties;
        this.defaultAgent = defaultAgent;
    }

    @GetMapping(value = "/config.js", produces = "application/javascript")
    public String config() {
        boolean workflows = properties.workflows() == null || properties.workflows().enabled();
        boolean generate = workflows && (properties.workflows() == null || properties.workflows().generateEnabled());
        StringBuilder json = new StringBuilder("{");
        json.append("\"oidcEnabled\":").append(flag("ENGINE_UI_OIDC_ENABLED", "engine.ui.oidc.enabled", false));
        appendString(json, "issuer", text("ENGINE_UI_OIDC_ISSUER", "engine.ui.oidc.issuer", ""));
        appendString(json, "clientId", text("ENGINE_UI_OIDC_CLIENT_ID", "engine.ui.oidc.client-id", "qoc-ui"));
        appendString(json, "audience", text("ENGINE_UI_OIDC_AUDIENCE", "engine.ui.oidc.audience", ""));
        appendString(json, "apiScope", text("ENGINE_UI_OIDC_API_SCOPE", "engine.ui.oidc.api-scope", ""));
        json.append(",\"workflowsEnabled\":").append(workflows);
        json.append(",\"workflowHitlEnabled\":").append(workflows);
        json.append(",\"hitlEnabled\":true");
        json.append(",\"generateEnabled\":").append(generate);
        json.append(",\"teamsEnabled\":").append(properties.team() != null && properties.team().available());
        appendString(json, "defaultAgent", defaultAgent == null ? "" : defaultAgent);
        json.append('}');
        return "window.QOC_AUTH = " + json + ";\n";
    }

    private static boolean flag(String envName, String propertyName, boolean fallback) {
        String value = text(envName, propertyName, null);
        if (value == null) return fallback;
        return "true".equalsIgnoreCase(value) || "1".equals(value) || "yes".equalsIgnoreCase(value);
    }

    private static String text(String envName, String propertyName, String fallback) {
        String value = System.getenv(envName);
        if (value == null || value.isBlank()) {
            value = System.getProperty(propertyName);
        }
        return value == null || value.isBlank() ? fallback : value;
    }

    private static void appendString(StringBuilder json, String key, String value) {
        if (value == null || value.isBlank()) return;
        json.append(",\"").append(key).append("\":\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> json.append("\\\"");
                case '\\' -> json.append("\\\\");
                case '\n' -> json.append("\\n");
                case '\r' -> json.append("\\r");
                default -> json.append(c);
            }
        }
        json.append('"');
    }
}
