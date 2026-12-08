package de.augmentia.qoc.team.app;

import de.augmentia.oc.engine.core.port.runtime.DecisionModel;
import de.augmentia.qoc.team.api.TeamFacade;
import de.augmentia.qoc.team.adapter.TeamPackSourceFactory;
import de.augmentia.qoc.team.port.AgentDirectory;
import de.augmentia.qoc.team.port.Clock;
import de.augmentia.qoc.team.port.MessageDirectory;
import de.augmentia.qoc.team.port.RoutineDirectory;
import de.augmentia.qoc.team.port.SessionGateway;
import de.augmentia.qoc.team.port.SkillDirectory;
import de.augmentia.qoc.team.port.TeamEventSink;
import de.augmentia.qoc.team.store.TeamPackSource;
import de.augmentia.qoc.team.store.TeamStore;

import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * Public entry point for the team implementation.
 *
 * <p>Hosts never instantiate {@link DefaultTeamFacade} directly; the factory
 * keeps the implementation package-private and wires the use cases.</p>
 */
public final class TeamFacadeFactory {

    private TeamFacadeFactory() {
    }

    public static TeamFacade create(TeamStore store, AgentDirectory agents, SessionGateway sessions,
                                    MessageDirectory messages, TeamEventSink events, Clock clock,
                                    BooleanSupplier enabled) {
        return create(store, agents, sessions, messages, events, clock, enabled,
                TeamPackSourceFactory.classpath(), null, null, null, Set.of("auto"),
                de.augmentia.qoc.team.api.TeamPolicy.defaults());
    }

    public static TeamFacade create(TeamStore store, AgentDirectory agents, SessionGateway sessions,
                                    MessageDirectory messages, TeamEventSink events, Clock clock,
                                    BooleanSupplier enabled, TeamPackSource packs,
                                    DecisionModel decisions, SkillDirectory skills,
                                    RoutineDirectory routines, Set<String> allowedModels) {
        return create(store, agents, sessions, messages, events, clock, enabled, packs, decisions,
                skills, routines, allowedModels, de.augmentia.qoc.team.api.TeamPolicy.defaults());
    }

    /**
     * @param defaultPolicy host policy used when a request leaves the policy at
     *                      the built-in defaults; an explicit non-default policy
     *                      in the request always wins
     */
    public static TeamFacade create(TeamStore store, AgentDirectory agents, SessionGateway sessions,
                                    MessageDirectory messages, TeamEventSink events, Clock clock,
                                    BooleanSupplier enabled, TeamPackSource packs,
                                    DecisionModel decisions, SkillDirectory skills,
                                    RoutineDirectory routines, Set<String> allowedModels,
                                    de.augmentia.qoc.team.api.TeamPolicy defaultPolicy) {
        if (store == null) throw new IllegalArgumentException("store must not be null");
        if (agents == null) throw new IllegalArgumentException("agents must not be null");
        if (sessions == null) throw new IllegalArgumentException("sessions must not be null");
        if (messages == null) throw new IllegalArgumentException("messages must not be null");
        if (events == null) throw new IllegalArgumentException("events must not be null");
        if (clock == null) throw new IllegalArgumentException("clock must not be null");
        TeamPackSource source = packs == null ? TeamPackSourceFactory.classpath() : packs;
        TeamPackValidator validator = new TeamPackValidator(allowedModels);
        TeamProvisioner provisioner = new TeamProvisioner(store, agents, source, validator,
                skills, routines, clock);
        return new DefaultTeamFacade(store, agents, sessions, messages, events, clock, enabled,
                defaultPolicy, provisioner, new TeamRouter(decisions), new TeamDiscussion(sessions),
                new TeamDelegationService(store, sessions, clock),
                new TeamHiringService(store, agents, messages, clock));
    }
}
