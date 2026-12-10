package de.augmentia.qoc.team.api;

import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.ProjectId;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What a person wants to create. The server may add or reject fields; it
 * never executes a plan that was sent along.
 *
 * <p>Agents created from a pack are always persisted in the agent store, so a
 * team survives a restart.</p>
 */
public record TeamSpec(
        ProjectId projectId,
        String name,
        String description,
        Option<String> packId,
        List<TeamMember> members,
        Map<String, String> names,     // pack slots -> chosen names
        Map<String, String> answers,   // answers to the pack asks
        TeamPolicy policy,
        String workspaceHint,
        Map<String, SlotOverride> overrides  // pack slots -> prompt/tool wishes
) {
    public TeamSpec {
        if (projectId == null) throw new IllegalArgumentException("projectId must not be null");
        if (name == null || name.isBlank()) throw new IllegalArgumentException("team name must not be blank");
        if (packId == null) packId = Option.none();
        members = members == null ? List.of() : List.copyOf(members);
        names = names == null ? Map.of() : Map.copyOf(names);
        answers = answers == null ? Map.of() : Map.copyOf(answers);
        policy = policy == null ? TeamPolicy.defaults() : policy;
        if (description == null) description = "";
        if (workspaceHint == null) workspaceHint = "";
        Map<String, SlotOverride> clean = new LinkedHashMap<>();
        if (overrides != null) {
            overrides.forEach((slot, value) -> {
                if (slot != null && !slot.isBlank() && value != null) clean.put(slot, value);
            });
        }
        overrides = Map.copyOf(clean);
    }

    /**
     * Per-slot content for a pack agent. {@code prompt} replaces the pack
     * persona; {@code tools} is only a wish list that the host clamps against
     * the caller's capabilities.
     */
    public record SlotOverride(String prompt, List<String> tools) {
        public SlotOverride {
            if (prompt == null) prompt = "";
            tools = tools == null ? List.of() : List.copyOf(tools);
        }

        public boolean hasPrompt() {
            return !prompt.isBlank();
        }
    }
}
