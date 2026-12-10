package de.augmentia.qoc.team.adapter;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.ProjectId;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.qoc.team.api.CreationId;
import de.augmentia.qoc.team.api.HireId;
import de.augmentia.qoc.team.api.IdempotencyKey;
import de.augmentia.qoc.team.api.TeamCreation;
import de.augmentia.qoc.team.api.TeamId;
import de.augmentia.qoc.team.domain.Team;
import de.augmentia.qoc.team.domain.TeamDelegation;
import de.augmentia.qoc.team.domain.TeamHire;
import de.augmentia.qoc.team.port.Clock;
import de.augmentia.qoc.team.store.TeamSessionRow;
import de.augmentia.qoc.team.store.TeamStore;
import de.augmentia.qoc.team.store.TeamTx;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Process-local store for tests, the {@code memory}/{@code file} deployment
 * modes and the extension proof. Every map is guarded by one lock; a failed
 * transaction restores a snapshot so a half-applied provisioning leaves no
 * traces.
 */
final class InMemoryTeamStore implements TeamTx {

    private final Map<String, Team> teams = new LinkedHashMap<>();
    private final Map<String, List<Member>> members = new LinkedHashMap<>();
    private final Map<String, TeamCreation> creations = new LinkedHashMap<>();
    private final Map<String, TeamSessionRow> sessions = new LinkedHashMap<>();
    private final Map<String, TeamDelegation> delegations = new LinkedHashMap<>();
    private final Map<String, TeamHire> hires = new LinkedHashMap<>();
    private final Map<String, Denial> denials = new LinkedHashMap<>();
    private final ReentrantLock lock = new ReentrantLock();
    private final Clock clock;

    InMemoryTeamStore(Clock clock) {
        if (clock == null) throw new IllegalArgumentException("clock must not be null");
        this.clock = clock;
    }

    private record Member(AgentId agentId, String role, boolean lead) {}

    private record Denial(String name, Instant at) {}

    @Override
    public Optional<Team> find(TeamId id) {
        lock.lock();
        try {
            return Optional.ofNullable(teams.get(id.value()));
        } finally {
            lock.unlock();
        }
    }

    @Override
    public List<Team> list(ProjectId project) {
        lock.lock();
        try {
            List<Team> out = new ArrayList<>();
            for (Team team : teams.values()) {
                if (project == null || team.projectId().equals(project)) out.add(team);
            }
            return List.copyOf(out);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void save(Team team) {
        if (team == null) throw new IllegalArgumentException("team must not be null");
        lock.lock();
        try {
            teams.put(team.id().value(), team);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void saveMember(TeamId team, AgentId agent, String role, boolean lead) {
        lock.lock();
        try {
            List<Member> current = new ArrayList<>(members.getOrDefault(team.value(), List.of()));
            current.removeIf(m -> m.agentId().equals(agent));
            current.add(new Member(agent, role == null ? "" : role, lead));
            members.put(team.value(), List.copyOf(current));
        } finally {
            lock.unlock();
        }
    }

    List<Member> membersOf(TeamId team) {
        lock.lock();
        try {
            return members.getOrDefault(team.value(), List.of());
        } finally {
            lock.unlock();
        }
    }

    @Override
    public java.util.List<de.augmentia.qoc.team.api.TeamMember> members(TeamId team) {
        lock.lock();
        try {
            return members.getOrDefault(team.value(), List.of()).stream()
                    .map(m -> new de.augmentia.qoc.team.api.TeamMember(m.agentId(), m.role(), m.lead()))
                    .toList();
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void archive(TeamId id, Instant at) {
        lock.lock();
        try {
            Team team = teams.get(id.value());
            if (team != null) {
                teams.put(id.value(), new Team(team.id(), team.projectId(), team.name(),
                        team.description(), team.leadAgentId(), team.policy(), team.workspaceHint(),
                        team.createdAt(), de.augmentia.oc.engine.core.model.Option.of(at)));
            }
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void delete(TeamId id) {
        if (id == null) throw new IllegalArgumentException("id must not be null");
        lock.lock();
        try {
            teams.remove(id.value());
            members.remove(id.value());
            sessions.entrySet().removeIf(e -> e.getValue().teamId().equals(id));
            delegations.entrySet().removeIf(e -> e.getValue().teamId().equals(id));
            hires.entrySet().removeIf(e -> e.getValue().teamId().equals(id));
            denials.keySet().removeIf(key -> key.startsWith(id.value() + "|"));
        } finally {
            lock.unlock();
        }
    }

    @Override
    public Optional<TeamCreation> creation(CreationId id) {
        lock.lock();
        try {
            return Optional.ofNullable(creations.get(id.value()));
        } finally {
            lock.unlock();
        }
    }

    @Override
    public Optional<TeamCreation> creationByKey(ProjectId project, IdempotencyKey key) {
        if (key == null) return Optional.empty();
        lock.lock();
        try {
            for (TeamCreation creation : creations.values()) {
                Team team = teams.get(creation.teamId().value());
                if (team != null && team.projectId().equals(project)
                        && key.value().equals(idemKeys.get(creation.id().value()))) {
                    return Optional.of(creation);
                }
            }
            return Optional.empty();
        } finally {
            lock.unlock();
        }
    }

    private final Map<String, String> idemKeys = new LinkedHashMap<>();

    @Override
    public void saveIdempotencyKey(CreationId creation, IdempotencyKey key) {
        if (creation == null || key == null) return;
        lock.lock();
        try {
            idemKeys.put(creation.value(), key.value());
        } finally {
            lock.unlock();
        }
    }

    @Override
    public List<TeamCreation> pendingCreations() {
        lock.lock();
        try {
            return creations.values().stream()
                    .filter(c -> "pending".equals(c.status()))
                    .toList();
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void saveCreation(TeamCreation creation) {
        if (creation == null) throw new IllegalArgumentException("creation must not be null");
        lock.lock();
        try {
            creations.put(creation.id().value(), creation);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void markCreation(CreationId id, String status) {
        lock.lock();
        try {
            TeamCreation current = creations.get(id.value());
            if (current == null) throw new IllegalArgumentException("unknown creation: " + id.value());
            creations.put(id.value(), new TeamCreation(current.id(), current.teamId(),
                    current.requestSha256(), current.result(), status,
                    current.createdAt(), current.undoUntil()));
        } finally {
            lock.unlock();
        }
    }

    @Override
    public Optional<TeamSessionRow> session(SessionId session) {
        lock.lock();
        try {
            return Optional.ofNullable(sessions.get(session.value()));
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void saveSession(TeamSessionRow row) {
        if (row == null) throw new IllegalArgumentException("row must not be null");
        lock.lock();
        try {
            sessions.put(row.sessionId().value(), row);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void archiveSessions(TeamId team, Instant at) {
        lock.lock();
        try {
            for (Map.Entry<String, TeamSessionRow> e : new ArrayList<>(sessions.entrySet())) {
                TeamSessionRow row = e.getValue();
                if (row.teamId().equals(team) && row.archivedAt().isEmpty()) {
                    sessions.put(e.getKey(), new TeamSessionRow(row.sessionId(), row.teamId(),
                            row.createdAt(), de.augmentia.oc.engine.core.model.Option.of(at)));
                }
            }
        } finally {
            lock.unlock();
        }
    }

    @Override
    public Optional<TeamDelegation> delegation(String id) {
        lock.lock();
        try {
            return Optional.ofNullable(delegations.get(id));
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void saveDelegation(TeamDelegation delegation) {
        if (delegation == null) throw new IllegalArgumentException("delegation must not be null");
        lock.lock();
        try {
            delegations.put(delegation.id(), delegation);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public Optional<TeamHire> hire(HireId id) {
        lock.lock();
        try {
            return Optional.ofNullable(hires.get(id.value()));
        } finally {
            lock.unlock();
        }
    }

    @Override
    public List<TeamHire> hires(TeamId team, String status) {
        lock.lock();
        try {
            return hires.values().stream()
                    .filter(h -> h.teamId().equals(team))
                    .filter(h -> status == null || status.equals(h.status()))
                    .toList();
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void saveHire(TeamHire hire) {
        if (hire == null) throw new IllegalArgumentException("hire must not be null");
        lock.lock();
        try {
            hires.put(hire.id().value(), hire);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public Optional<Instant> denial(TeamId team, String roleKey) {
        lock.lock();
        try {
            Denial denial = denials.get(team.value() + "|" + (roleKey == null ? "" : roleKey));
            return denial == null ? Optional.empty() : Optional.of(denial.at());
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void saveDenial(TeamId team, String roleKey, String name, Instant at) {
        lock.lock();
        try {
            denials.put(team.value() + "|" + (roleKey == null ? "" : roleKey),
                    new Denial(name == null ? "" : name, at == null ? clock.now() : at));
        } finally {
            lock.unlock();
        }
    }

    @Override
    public <T> T inTransaction(TransactionWork<T> work) {
        if (work == null) throw new IllegalArgumentException("work must not be null");
        lock.lock();
        try {
            Snapshot snapshot = snapshot();
            try {
                return work.run(this);
            } catch (RuntimeException e) {
                restore(snapshot);
                throw e;
            }
        } finally {
            lock.unlock();
        }
    }

    private record Snapshot(Map<String, Team> teams, Map<String, List<Member>> members,
                            Map<String, TeamCreation> creations, Map<String, TeamSessionRow> sessions,
                            Map<String, TeamDelegation> delegations, Map<String, TeamHire> hires,
                            Map<String, Denial> denials, Map<String, String> idemKeys) {}

    private Snapshot snapshot() {
        return new Snapshot(new LinkedHashMap<>(teams), new LinkedHashMap<>(members),
                new LinkedHashMap<>(creations), new LinkedHashMap<>(sessions),
                new LinkedHashMap<>(delegations), new LinkedHashMap<>(hires),
                new LinkedHashMap<>(denials), new LinkedHashMap<>(idemKeys));
    }

    private void restore(Snapshot s) {
        teams.clear(); teams.putAll(s.teams());
        members.clear(); members.putAll(s.members());
        creations.clear(); creations.putAll(s.creations());
        sessions.clear(); sessions.putAll(s.sessions());
        delegations.clear(); delegations.putAll(s.delegations());
        hires.clear(); hires.putAll(s.hires());
        denials.clear(); denials.putAll(s.denials());
        idemKeys.clear(); idemKeys.putAll(s.idemKeys());
    }
}
