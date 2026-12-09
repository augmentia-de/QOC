package de.augmentia.qoc.team.api;

import de.augmentia.oc.engine.core.model.AgentId;

import java.util.List;

/** Result of an undo: what was removed, what was kept on purpose. */
public record UndoResult(boolean undone, List<String> removed, List<String> kept) {
    public UndoResult {
        removed = removed == null ? List.of() : List.copyOf(removed);
        kept = kept == null ? List.of() : List.copyOf(kept);
    }
}
