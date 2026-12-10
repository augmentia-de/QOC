package de.augmentia.qoc.team.api;

import java.util.List;

/**
 * Content view of a team pack for the UI.
 *
 * <p>A pack carries only content: agent slots, asks and texts. Authority
 * (tools, permissions, providers, approvals) can never come from a pack, so
 * this view cannot leak it either.</p>
 */
public record PackView(
        String id,
        String version,
        String label,
        String description,
        String instructions,
        String workspaceHint,
        List<SlotView> agents,
        List<AskView> asks,
        List<String> firstPrompts,
        int skillCount,
        int routineCount
) {
    public PackView {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("pack id must not be blank");
        if (version == null) version = "";
        if (label == null || label.isBlank()) label = id;
        if (description == null) description = "";
        if (instructions == null) instructions = "";
        if (workspaceHint == null) workspaceHint = "";
        agents = agents == null ? List.of() : List.copyOf(agents);
        asks = asks == null ? List.of() : List.copyOf(asks);
        firstPrompts = firstPrompts == null ? List.of() : List.copyOf(firstPrompts);
    }

    /** One agent slot the pack plans; the lead slot is marked. */
    public record SlotView(String slot, boolean lead, String name, String role, String model,
                           String persona) {
        public SlotView {
            if (slot == null || slot.isBlank()) throw new IllegalArgumentException("slot must not be blank");
            if (name == null || name.isBlank()) name = slot;
            if (role == null) role = "";
            if (model == null || model.isBlank()) model = "auto";
            if (persona == null) persona = "";
        }
    }

    /** One question the pack asks the operator before apply. */
    public record AskView(String id, String label, String example) {
        public AskView {
            if (id == null || id.isBlank()) throw new IllegalArgumentException("ask id must not be blank");
            if (label == null || label.isBlank()) label = id;
            if (example == null) example = "";
        }
    }
}
