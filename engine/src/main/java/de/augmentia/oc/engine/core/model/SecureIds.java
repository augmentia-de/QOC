package de.augmentia.oc.engine.core.model;

import java.security.SecureRandom;

/**
 * Shared cryptographically strong random source for opaque identifiers.
 * A single {@link SecureRandom} avoids re-seeding a new instance for every
 * message, call and event id.
 */
final class SecureIds {

    private static final SecureRandom RANDOM = new SecureRandom();

    private SecureIds() {}

    static void nextBytes(byte[] bytes) {
        if (bytes == null) throw new IllegalArgumentException("bytes must not be null");
        RANDOM.nextBytes(bytes);
    }
}
