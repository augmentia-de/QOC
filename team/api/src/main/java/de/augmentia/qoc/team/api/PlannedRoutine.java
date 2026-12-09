package de.augmentia.qoc.team.api;

/** One routine the preview would create. Routines are always created disabled. */
public record PlannedRoutine(String ownerSlot, String name, String cron) {
    public PlannedRoutine {
        if (ownerSlot == null) ownerSlot = "";
        if (name == null) name = "";
        if (cron == null) cron = "";
    }
}
