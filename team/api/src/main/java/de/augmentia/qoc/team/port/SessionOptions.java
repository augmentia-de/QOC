package de.augmentia.qoc.team.port;

/** Options for one team-driven agent run. */
public record SessionOptions(String purpose, String idempotencyKey, int maxTurns) {
    public SessionOptions {
        if (purpose == null) purpose = "";
        if (idempotencyKey == null) idempotencyKey = "";
        if (maxTurns < 0) maxTurns = 0;
    }

    public static SessionOptions of(String purpose) {
        return new SessionOptions(purpose, "", 0);
    }
}
