package de.augmentia.qoc.team.quarkus;

import de.augmentia.qoc.team.adapter.TeamStoreFactory;
import de.augmentia.qoc.team.api.TeamFacade;
import de.augmentia.qoc.team.app.TeamFacadeFactory;
import de.augmentia.qoc.team.port.AgentDirectory;
import de.augmentia.qoc.team.port.Clock;
import de.augmentia.qoc.team.port.MessageDirectory;
import de.augmentia.qoc.team.port.SessionGateway;
import de.augmentia.qoc.team.port.TeamEventSink;
import de.augmentia.qoc.team.store.TeamPackSource;
import de.augmentia.qoc.team.store.TeamStore;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import javax.sql.DataSource;
import java.time.Instant;

/**
 * CDI producer for the team implementation.
 *
 * <p>The extension imports only the public factories of {@code qoc-team}; the
 * application ports ({@link AgentDirectory}, {@link SessionGateway},
 * {@link MessageDirectory}, {@link TeamEventSink}) are implemented in the app
 * module and injected here.</p>
 */
@ApplicationScoped
public class TeamBeans {

    @Inject
    Instance<DataSource> dataSource;

    @Inject
    AgentDirectory agents;

    @Inject
    SessionGateway sessions;

    @Inject
    MessageDirectory messages;

    @Inject
    TeamEventSink events;

    @Inject
    Instance<TeamPackSource> packs;

    @ConfigProperty(name = "qoc.team.enabled", defaultValue = "false")
    boolean enabled;

    @ConfigProperty(name = "engine.storage", defaultValue = "postgres")
    String storage;

    @ConfigProperty(name = "qoc.team.routing.default", defaultValue = "auto")
    String routingDefault;

    @ConfigProperty(name = "qoc.team.discuss.max-turns", defaultValue = "5")
    int maxDiscussionTurns;

    @ConfigProperty(name = "qoc.team.delegation.max-per-request", defaultValue = "64")
    int maxDelegationsPerRequest;

    @ConfigProperty(name = "qoc.team.hiring.mode", defaultValue = "ask")
    String hiringMode;

    @ConfigProperty(name = "qoc.team.hiring.auto-cap-per-day", defaultValue = "3")
    int autoHireCapPerDay;

    @ConfigProperty(name = "qoc.team.packs.location", defaultValue = "classpath:")
    String packsLocation;

    @ConfigProperty(name = "qoc.team.allowed-models", defaultValue = "auto")
    String allowedModels;

    @Produces
    @ApplicationScoped
    public Clock teamClock() {
        return Instant::now;
    }

    @Produces
    @ApplicationScoped
    public TeamStore teamStore(Clock clock) {
        boolean memory = "memory".equalsIgnoreCase(storage) || "file".equalsIgnoreCase(storage);
        return (!memory && dataSource.isResolvable())
                ? TeamStoreFactory.jdbc(dataSource.get())
                : TeamStoreFactory.inMemory(clock);
    }

    @Produces
    @ApplicationScoped
    public TeamFacade teamFacade(TeamStore store, Clock clock) {
        TeamPackSource packSource = packs != null && packs.isResolvable()
                ? packs.get()
                : de.augmentia.qoc.team.adapter.TeamPackSourceFactory.create(packsLocation);
        java.util.Set<String> models = java.util.Arrays.stream(allowedModels.split(","))
                .map(String::trim).filter(model -> !model.isBlank())
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        if (models.isEmpty()) models = java.util.Set.of("auto");
        de.augmentia.qoc.team.api.TeamPolicy policy = new de.augmentia.qoc.team.api.TeamPolicy(
                routingDefault, hiringMode, autoHireCapPerDay, maxDiscussionTurns, 2,
                maxDelegationsPerRequest);
        return TeamFacadeFactory.create(store, agents, sessions, messages, events, clock,
                () -> enabled, packSource, null, null, null, models, policy);
    }
}
