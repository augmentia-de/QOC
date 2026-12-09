package de.augmentia.qoc.host.http.dto;

/**
 * Session summary exposed by the REST API (ported from the Quarkus host).
 */
public record SessionDto(String id, String title, String agent, String directory,
                         String cost, long tokens, String created,
                         String teamId, String teamName) {

    public SessionDto(String id, String title, String agent, String directory,
                      String cost, long tokens, String created) {
        this(id, title, agent, directory, cost, tokens, created, "", "");
    }
}
