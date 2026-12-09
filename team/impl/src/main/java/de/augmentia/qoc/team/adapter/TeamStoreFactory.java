package de.augmentia.qoc.team.adapter;

/**
 * Public factory for {@link de.augmentia.qoc.team.store.TeamStore}.
 *
 * <p>The implementation classes stay package-private so the extension can only
 * obtain a store through this factory.</p>
 */
public final class TeamStoreFactory {

    private TeamStoreFactory() {
    }

    public static de.augmentia.qoc.team.store.TeamStore jdbc(javax.sql.DataSource dataSource) {
        return new JdbcTeamStore(dataSource);
    }

    public static de.augmentia.qoc.team.store.TeamStore inMemory(
            de.augmentia.qoc.team.port.Clock clock) {
        return new InMemoryTeamStore(clock);
    }
}
