package de.augmentia.oc.engine.core.model;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Isolation scope for long-term memory facts.
 *
 * <p>{@link #global()} is the legacy/default scope. Stores compare the full
 * scope, so a scoped query only sees facts with exactly the same tenant,
 * project and owner. Existing facts migrate to the global scope.</p>
 */
public record MemoryScope(String tenant, String project, String owner) {

    public static final int MAX_LENGTH = 255;

    public MemoryScope {
        tenant = normalize("tenant", tenant);
        project = normalize("project", project);
        owner = normalize("owner", owner);
    }

    public static MemoryScope global() {
        return new MemoryScope("", "", "");
    }

    public static MemoryScope of(String tenant, String project, String owner) {
        return new MemoryScope(tenant, project, owner);
    }

    public static MemoryScope project(String project, String owner) {
        return new MemoryScope("", project, owner);
    }

    /**
     * Stable project scope derived from the workspace directory. Session
     * project ids are random per session, so they are unsuitable for shared
     * long-term memory.
     */
    public static MemoryScope workspace(Path directory, String owner) {
        if (directory == null) return new MemoryScope("", "", owner);
        String canonical = directory.toAbsolutePath().normalize().toString();
        return new MemoryScope("", "ws_" + sha256(canonical), owner);
    }

    public boolean isGlobal() {
        return tenant.isEmpty() && project.isEmpty() && owner.isEmpty();
    }

    /** Stable key used by adapters and cache keys. */
    public String key() {
        return tenant + "|" + project + "|" + owner;
    }

    /**
     * Storage key that keeps the same logical fact id usable in different
     * scopes. Adapters store this value in a unique column.
     */
    public String storageId(String factId) {
        if (factId == null || factId.isBlank()) {
            throw new IllegalArgumentException("factId must not be blank");
        }
        return key() + "|" + factId;
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    private static String normalize(String field, String value) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.length() > MAX_LENGTH) {
            throw new IllegalArgumentException(field + " is too long (max " + MAX_LENGTH + " characters)");
        }
        if (normalized.indexOf('|') >= 0 || normalized.indexOf('\u0000') >= 0) {
            throw new IllegalArgumentException(field + " must not contain '|' or NUL");
        }
        return normalized;
    }

    @Override
    public String toString() {
        return isGlobal() ? "global" : key();
    }
}
