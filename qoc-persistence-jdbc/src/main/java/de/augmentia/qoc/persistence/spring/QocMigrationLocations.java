package de.augmentia.qoc.persistence.spring;

/**
 * Flyway locations of the three schemas that share one data source.
 *
 * <p>Order matters: the QOC engine schema first, then the Spring AI Session
 * schema (a plain SQL script shipped by {@code spring-ai-session-jdbc}), then
 * the team schema (V100+). The QOC engine migrations own V1–V99; team uses
 * V100 and above; the Spring session schema is not versioned and runs as an
 * idempotent bootstrap script.</p>
 */
public final class QocMigrationLocations {

    /** QOC engine schema (V1–V99). */
    public static final String QOC_ENGINE = "classpath:db/migration";

    /** Team schema (V100+). */
    public static final String QOC_TEAM = "classpath:db/migration/team";

    /** Spring AI Session schema for PostgreSQL. */
    public static final String SPRING_SESSION_POSTGRES =
            "classpath:org/springframework/ai/session/jdbc/schema-postgresql.sql";

    /** Spring AI Session schema for H2. */
    public static final String SPRING_SESSION_H2 =
            "classpath:org/springframework/ai/session/jdbc/schema-h2.sql";

    private QocMigrationLocations() {
    }
}
