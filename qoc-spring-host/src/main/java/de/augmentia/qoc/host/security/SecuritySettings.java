package de.augmentia.qoc.host.security;

import de.augmentia.oc.engine.core.json.Json;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.json.Result;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Security settings, ported from the Quarkus {@code SecurityConfig}: the
 * effective mode comes from {@code engine.security.mode}, then the system
 * property/environment, then the user settings file; a configured password
 * upgrades {@code NONE} to {@code BASIC}.
 */
public final class SecuritySettings {

    private final String configuredMode;
    private final String configuredTrustedProxies;
    private final String password;

    public SecuritySettings(String configuredMode, String configuredTrustedProxies, String password) {
        this.configuredMode = configuredMode;
        this.configuredTrustedProxies = configuredTrustedProxies;
        this.password = password;
    }

    public AuthMode mode() {
        String authMode = configuredMode;
        if (authMode == null || authMode.isBlank()) {
            authMode = System.getProperty("engine.security.mode", System.getenv("ENGINE_SECURITY_MODE"));
        }
        if (authMode == null || authMode.isBlank()) {
            authMode = readFromSettings("security.mode");
        }
        AuthMode resolved = AuthMode.from(authMode);
        if (resolved == AuthMode.NONE && password != null && !password.isBlank()) {
            return AuthMode.BASIC;
        }
        return resolved;
    }

    public boolean authenticationRequired() {
        AuthMode mode = mode();
        return mode == AuthMode.BASIC || mode == AuthMode.OIDC || mode == AuthMode.PROXY
                || mode == AuthMode.MCP_OAUTH;
    }

    public List<String> trustedProxies() {
        if (configuredTrustedProxies != null && !configuredTrustedProxies.isBlank()) {
            List<String> configured = new ArrayList<>();
            for (String part : configuredTrustedProxies.split(",")) {
                String value = part.trim();
                if (!value.isEmpty()) configured.add(value);
            }
            if (!configured.isEmpty()) return List.copyOf(configured);
        }
        List<String> fromGlobal = readStringList(settingsPath(), "security.trustedProxies");
        return fromGlobal == null ? List.of() : fromGlobal;
    }

    private static Path settingsPath() {
        return Path.of(System.getProperty("user.home", "."), ".config", "opencode", "settings.json");
    }

    private String readFromSettings(String key) {
        try {
            return readValue(settingsPath(), key);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String readValue(Path path, String key) {
        JsonValue root = read(path);
        if (root == null) return null;
        JsonValue current = root;
        String[] parts = key.split("\\.");
        for (int i = 0; i < parts.length - 1; i++) {
            if (!(current instanceof JsonValue.Obj obj)) return null;
            current = obj.values().get(parts[i]);
        }
        if (current instanceof JsonValue.Obj obj) {
            JsonValue value = obj.values().get(parts[parts.length - 1]);
            if (value instanceof JsonValue.Str str) return str.value();
        }
        return null;
    }

    private static List<String> readStringList(Path path, String key) {
        JsonValue root = read(path);
        if (root == null) return null;
        JsonValue current = root;
        String[] parts = key.split("\\.");
        for (int i = 0; i < parts.length - 1; i++) {
            if (!(current instanceof JsonValue.Obj obj)) return null;
            current = obj.values().get(parts[i]);
        }
        if (!(current instanceof JsonValue.Obj obj)) return null;
        if (!(obj.values().get(parts[parts.length - 1]) instanceof JsonValue.Arr arr)) return null;
        List<String> result = new ArrayList<>();
        for (JsonValue item : arr.values()) {
            if (item instanceof JsonValue.Str str && !str.value().isBlank()) result.add(str.value());
        }
        return result.isEmpty() ? null : result;
    }

    private static JsonValue read(Path path) {
        if (!Files.exists(path)) return null;
        try {
            Result<JsonValue> parsed = Json.parse(Files.readString(path));
            return parsed.isOk() ? parsed.valueOrNull() : null;
        } catch (Exception e) {
            return null;
        }
    }
}
