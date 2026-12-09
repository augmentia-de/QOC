package de.augmentia.qoc.team.api;

/**
 * Client supplied key that makes a provisioning request idempotent. Reusing a
 * key with a different request body is a conflict, not a second team.
 */
public record IdempotencyKey(String value) {
    public IdempotencyKey {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("idempotency key must not be blank");
        if (value.length() > 200) throw new IllegalArgumentException("idempotency key is longer than 200");
    }

    @Override
    public String toString() {
        return value;
    }
}
