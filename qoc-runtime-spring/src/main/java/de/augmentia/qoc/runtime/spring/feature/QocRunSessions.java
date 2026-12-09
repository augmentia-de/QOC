package de.augmentia.qoc.runtime.spring.feature;

import de.augmentia.oc.engine.core.model.SessionId;
import org.springframework.ai.agent.RunIdentification;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Maps a Spring AI Agent {@link RunIdentification} to a QOC
 * {@link SessionId}.
 *
 * <p>A Spring session id is an arbitrary string (a UUID by default); a QOC
 * session id must match {@code ses_[0-9a-f...]}. An id that already is a QOC
 * session id is used as is; every other id is mapped deterministically by
 * hashing, so the same Spring session always reaches the same QOC claim and
 * journal aggregate.</p>
 */
public final class QocRunSessions {

    private QocRunSessions() {
    }

    public static SessionId of(RunIdentification runId) {
        if (runId == null || runId.sessionId() == null || runId.sessionId().isBlank()) {
            throw new IllegalArgumentException("runId with a sessionId is required");
        }
        String raw = runId.sessionId();
        if (raw.startsWith("ses_")) {
            try {
                return SessionId.parse(raw);
            } catch (IllegalArgumentException ignored) {
                // Not a QOC-shaped id; fall through to the stable hash.
            }
        }
        return SessionId.parse("ses_" + sha256(raw).substring(0, 32));
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
