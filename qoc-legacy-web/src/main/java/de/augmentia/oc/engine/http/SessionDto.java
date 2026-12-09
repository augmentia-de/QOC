package de.augmentia.oc.engine.http;

/**
 * Session summary exposed by the REST API.
 *
 * <p>{@code teamId}/{@code teamName} are set only for team chat sessions; the
 * chat UI uses them to show one team entry instead of the lead agent.</p>
 */
public record SessionDto(String id, String title, String agent, String directory,
                         String cost, long tokens, String created,
                         String teamId, String teamName) {

    /** Backwards-compatible constructor for owner-less/team-less callers. */
    public SessionDto(String id, String title, String agent, String directory,
                      String cost, long tokens, String created) {
        this(id, title, agent, directory, cost, tokens, created, "", "");
    }
}
