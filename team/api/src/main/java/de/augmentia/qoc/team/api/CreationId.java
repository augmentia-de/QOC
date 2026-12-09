package de.augmentia.qoc.team.api;

/** Identifier of one provisioning attempt; the handle for undo. */
public record CreationId(String value) {
    public CreationId {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("creation id must not be blank");
    }

    @Override
    public String toString() {
        return value;
    }
}
