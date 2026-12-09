package de.augmentia.qoc.team.api;

/** One skill the preview would create. */
public record PlannedSkill(String ownerSlot, String name) {
    public PlannedSkill {
        if (ownerSlot == null) ownerSlot = "";
        if (name == null) name = "";
    }
}
