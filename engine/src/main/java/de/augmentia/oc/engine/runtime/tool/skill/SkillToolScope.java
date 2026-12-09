package de.augmentia.oc.engine.runtime.tool.skill;

import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.runtime.tool.registry.Registration;
import de.augmentia.oc.engine.runtime.tool.registry.ToolRegistry;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Per-session scoping of tools contributed by activated skills.
 *
 * <p>Activation registers the skill's tools in the {@link ToolRegistry}. The
 * current request keeps its frozen snapshot; the next request sees the tools.
 * Deactivation closes the registrations, so the registry re-exposes the
 * predecessor and the next snapshot no longer contains them. Nothing is ever
 * injected into an already running request.</p>
 */
public final class SkillToolScope {

    private final Map<String, Map<String, List<Registration>>> sessions = new HashMap<>();

    /**
     * Registers the tools of one skill for a session.
     *
     * @return {@code true} when the skill was activated, {@code false} when it
     *         was already active
     */
    public synchronized boolean activate(String sessionId, String skillName,
                                         ToolRegistry registry, List<ToolDefinition> tools) {
        if (sessionId == null || sessionId.isBlank()) {
            throw new IllegalArgumentException("sessionId must not be blank");
        }
        if (skillName == null || skillName.isBlank()) {
            throw new IllegalArgumentException("skillName must not be blank");
        }
        if (registry == null) throw new IllegalArgumentException("registry must not be null");
        Map<String, List<Registration>> skills =
                sessions.computeIfAbsent(sessionId, ignored -> new LinkedHashMap<>());
        if (skills.containsKey(skillName)) return false;
        List<Registration> registrations = new ArrayList<>();
        for (ToolDefinition tool : tools == null ? List.<ToolDefinition>of() : tools) {
            if (tool != null) registrations.add(registry.register(tool));
        }
        skills.put(skillName, registrations);
        return true;
    }

    /** Closes the skill's registrations; the next snapshot no longer sees them. */
    public synchronized void deactivate(String sessionId, String skillName) {
        Map<String, List<Registration>> skills = sessions.get(sessionId);
        if (skills == null) return;
        List<Registration> registrations = skills.remove(skillName);
        if (registrations != null) registrations.forEach(Registration::close);
        if (skills.isEmpty()) sessions.remove(sessionId);
    }

    /** Closes every skill of the session (session end). */
    public synchronized void clear(String sessionId) {
        Map<String, List<Registration>> skills = sessions.remove(sessionId);
        if (skills != null) {
            for (List<Registration> registrations : skills.values()) {
                registrations.forEach(Registration::close);
            }
        }
    }

    public synchronized List<String> activated(String sessionId) {
        Map<String, List<Registration>> skills = sessions.get(sessionId);
        return skills == null ? List.of() : List.copyOf(skills.keySet());
    }

    public synchronized boolean isActive(String sessionId, String skillName) {
        Map<String, List<Registration>> skills = sessions.get(sessionId);
        return skills != null && skills.containsKey(skillName);
    }
}
