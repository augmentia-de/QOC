package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.json.Json;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.json.JsonValues;
import de.augmentia.oc.engine.core.model.AgentId;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

/**
 * Agent catalogue operations: file authoring, server fetch, transient agents
 * and derived metadata. The HTTP resource and the engine only delegate.
 */
public final class AgentCatalogueService {

    private static final Logger LOG = Logger.getLogger(AgentCatalogueService.class.getName());

    private final EngineConfig config;
    private final AgentCatalogue agentCatalogue;
    private final Runnable reload;

    public AgentCatalogueService(EngineConfig config, AgentCatalogue agentCatalogue, Runnable reload) {
        if (agentCatalogue == null) throw new IllegalArgumentException("agentCatalogue must not be null");
        this.config = config;
        this.agentCatalogue = agentCatalogue;
        this.reload = reload == null ? () -> { } : reload;
    }

    public void createAgent(String name, String content) {
        String safe = safeName(name);
        try {
            Path dir = agentDirectory();
            Files.createDirectories(dir);
            Files.writeString(dir.resolve(safe + ".md"), content == null ? "" : content,
                    StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.TRUNCATE_EXISTING);
            reload.run();
        } catch (IOException e) {
            throw new java.io.UncheckedIOException("cannot create agent: " + name, e);
        }
    }

    public void deleteAgent(String name) {
        String safe = safeName(name);
        if (safe.equalsIgnoreCase("build") || safe.equalsIgnoreCase("plan")) {
            throw new IllegalArgumentException("cannot delete baseline agent: " + safe);
        }
        try {
            Files.deleteIfExists(agentDirectory().resolve(safe + ".md"));
            reload.run();
        } catch (IOException e) {
            throw new java.io.UncheckedIOException("cannot delete agent: " + name, e);
        }
    }

    public Map<String, Object> fetchAgentConfig(String name, String callerToken) {
        if (name == null || name.isBlank() || config == null) return null;
        String sourceUrl = config.agentSourceUrl();
        if (sourceUrl == null || sourceUrl.isBlank()) return null;
        String baseUrl = sourceUrl.endsWith("/") ? sourceUrl.substring(0, sourceUrl.length() - 1) : sourceUrl;
        try {
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(10))
                    .build();
            HttpRequest.Builder request = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/api/agent/"
                            + URLEncoder.encode(name, StandardCharsets.UTF_8)))
                    .timeout(Duration.ofSeconds(30))
                    .GET();
            String token = callerToken != null && !callerToken.isBlank()
                    ? callerToken : config.agentSourceToken();
            if (token != null && !token.isBlank()) {
                request.header("Authorization", "Bearer " + token);
            }
            HttpResponse<String> response = client.send(request.build(),
                    HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                LOG.warning("agent fetch: server returned " + response.statusCode() + " for " + name);
                return null;
            }
            JsonValue parsed = Json.parse(response.body()).valueOrNull();
            if (!(parsed instanceof JsonValue.Obj obj)) return null;
            JsonValue configValue = obj.values().get("config");
            if (!(configValue instanceof JsonValue.Obj configObj)) return null;
            Object javaConfig = JsonValues.toJava(configObj);
            if (!(javaConfig instanceof Map<?, ?> map)) return null;
            Map<String, Object> result = new LinkedHashMap<>();
            map.forEach((key, value) -> result.put(String.valueOf(key), value));
            return result;
        } catch (Exception e) {
            LOG.warning("agent fetch failed for " + name + ": " + e.getMessage());
            return null;
        }
    }

    public JsonValue.Obj agentConfig(String name) {
        if (name == null || name.isBlank()) return null;
        EngineConfig.AgentConfig cfg = agentCatalogue.config(name);
        if (cfg == null) return null;
        return EngineConfig.agentToJson(cfg, agentCatalogue.agentSkills(name));
    }

    public void defineTransientAgent(String name, Map<String, Object> config) {
        JsonValue value = JsonValues.fromJava(config);
        if (!(value instanceof JsonValue.Obj obj)) {
            throw new IllegalArgumentException("invalid agent config");
        }
        defineTransientAgent(name, EngineConfig.agentFromJson(obj),
                EngineConfig.agentSkillsFromJson(obj));
    }

    public void defineTransientAgent(String name, EngineConfig.AgentConfig cfg,
                                     EngineConfig.AgentSkillsConfig skills) {
        agentCatalogue.define(name, cfg, skills);
    }

    public void removeTransientAgent(String name) {
        agentCatalogue.remove(name);
    }

    public boolean hasAgent(String name) {
        return name != null && !name.isBlank() && agentCatalogue.config(name) != null;
    }

    public List<AgentCatalogue.AgentDto> agents() {
        return agentCatalogue.list();
    }

    public boolean agentAllowed(String selector, List<String> principalRoles) {
        if (selector == null || selector.isBlank()) return true;
        AgentCatalogue.AgentDto found = agentCatalogue.list().stream()
                .filter(agent -> agent.name().equalsIgnoreCase(selector)
                        || agent.id().equalsIgnoreCase(selector))
                .findFirst()
                .orElse(null);
        return found == null || agentCatalogue.isAllowed(found.name(), principalRoles);
    }

    public String agentContent(String name) {
        String safe = safeOrNull(name);
        if (safe == null) return null;
        try {
            Path file = agentDirectory().resolve(safe + ".md");
            return Files.isRegularFile(file) ? Files.readString(file, StandardCharsets.UTF_8) : null;
        } catch (IOException e) {
            return null;
        }
    }

    public String agentHash(String name) {
        String content = agentContent(name);
        if (content == null) return null;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(content.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder();
            for (byte value : digest) result.append(String.format("%02x", value));
            return result.toString();
        } catch (NoSuchAlgorithmException e) {
            return null;
        }
    }

    public String agentUpdatedAt(String name) {
        String safe = safeOrNull(name);
        if (safe == null) return null;
        try {
            Path file = agentDirectory().resolve(safe + ".md");
            if (!Files.isRegularFile(file)) return null;
            return Instant.ofEpochMilli(Files.getLastModifiedTime(file).toMillis()).toString();
        } catch (IOException e) {
            return null;
        }
    }

    public String agentName(AgentId id) {
        return agentCatalogue.nameOf(id);
    }

    private static Path agentDirectory() {
        return Path.of(System.getProperty("user.home", "."), ".config", "opencode", "agents");
    }

    private static String safeName(String name) {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("agent name must not be blank");
        String safe = name.trim().replaceAll("[^A-Za-z0-9_-]", "_");
        if (safe.isBlank()) throw new IllegalArgumentException("invalid agent name");
        return safe;
    }

    private static String safeOrNull(String name) {
        if (name == null || name.isBlank()) return null;
        String safe = name.trim().replaceAll("[^A-Za-z0-9_-]", "_");
        return safe.isBlank() ? null : safe;
    }
}
