package de.augmentia.qoc.team.api;

/** Identifier of a hire proposal. */
public record HireId(String value) {
    public HireId {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("hire id must not be blank");
    }

    @Override
    public String toString() {
        return value;
    }
}
