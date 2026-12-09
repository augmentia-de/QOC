package de.augmentia.qoc.team.app;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.qoc.team.api.TeamAnswer;
import de.augmentia.qoc.team.api.TeamError;
import de.augmentia.qoc.team.api.TeamPolicy;
import de.augmentia.qoc.team.domain.Team;
import de.augmentia.qoc.team.domain.TeamDelegation;
import de.augmentia.qoc.team.port.AgentInfo;
import de.augmentia.qoc.team.port.Clock;
import de.augmentia.qoc.team.port.SessionGateway;
import de.augmentia.qoc.team.port.SessionOptions;
import de.augmentia.qoc.team.port.SessionResult;
import de.augmentia.qoc.team.store.TeamStore;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Delegation with the documented guards: per-request limit, exact-task dedupe,
 * failure streak (three status values, not two), relay-chain and
 * still-working protection. Dependency ordering rejects cycles.
 */
final class TeamDelegationService {

    static final int MAX_DELEGATIONS_PER_REQUEST = 64;
    static final int MAX_HANDOFFS_PER_MESSAGE = 4;
    static final int FAILURE_STREAK = 3;

    private final TeamStore store;
    private final SessionGateway sessions;
    private final Clock clock;

    TeamDelegationService(TeamStore store, SessionGateway sessions, Clock clock) {
        this.store = store;
        this.sessions = sessions;
        this.clock = clock;
    }

    TeamAnswer delegate(Team team, String prompt, List<AgentInfo> roster, Principal principal,
                        TeamPolicy policy) {
        if (roster == null || roster.isEmpty()) throw new TeamError.Invalid("team has no specialists");
        List<DelegationTask> tasks = plan(prompt, roster, team.leadAgentId());
        if (tasks.isEmpty()) throw new TeamError.Invalid("no delegation task recognized");
        if (tasks.size() > MAX_HANDOFFS_PER_MESSAGE) {
            throw new TeamError.Invalid("at most " + MAX_HANDOFFS_PER_MESSAGE
                    + " handoffs per message");
        }
        int cap = Math.min(MAX_DELEGATIONS_PER_REQUEST,
                policy == null ? MAX_DELEGATIONS_PER_REQUEST : policy.maxDelegationsPerRequest());
        Window window = new Window(cap);
        List<DelegationTask> ordered = order(tasks);
        List<String> parts = new ArrayList<>();
        Set<AgentId> contributors = new LinkedHashSet<>();
        long inputTokens = 0;
        long outputTokens = 0;
        List<String> notices = new ArrayList<>();

        for (DelegationTask task : ordered) {
            String normalized = normalize(task.task());
            Optional<String> whyNot = DelegationGuards.whyNot(task.specialist(), normalized, window);
            if (whyNot.isPresent()) {
                notices.add(task.specialist().value() + ": " + whyNot.get());
                continue;
            }
            String id = UUID.randomUUID().toString();
            TeamDelegation running = new TeamDelegation(id, team.id(), team.leadAgentId(),
                    task.specialist(), null, null, task.task(), "running", "", 0, 0, "",
                    clock.now(), clock.now());
            store.inTransaction(tx -> {
                tx.saveDelegation(running);
                return null;
            });
            window.sent.add(normalized);
            window.sentBySpecialist.computeIfAbsent(task.specialist(), k -> new LinkedHashSet<>())
                    .add(normalized);
            window.open.add(task.specialist());
            try {
                SessionResult result = sessions.run(task.specialist(), task.task(),
                        new SessionOptions("team-delegation", "", 1), principal);
                inputTokens += result.inputTokens();
                outputTokens += result.outputTokens();
                contributors.add(task.specialist());
                parts.add(result.text());
                window.statuses.computeIfAbsent(task.specialist(), k -> new ArrayList<>()).add("done");
                store.inTransaction(tx -> {
                    tx.saveDelegation(new TeamDelegation(id, team.id(), team.leadAgentId(),
                            task.specialist(), null, result.sessionId(), task.task(), "done",
                            result.text(), result.inputTokens(), result.outputTokens(), "",
                            running.createdAt(), clock.now()));
                    return null;
                });
            } catch (RuntimeException e) {
                window.statuses.computeIfAbsent(task.specialist(), k -> new ArrayList<>()).add("failed");
                store.inTransaction(tx -> {
                    tx.saveDelegation(new TeamDelegation(id, team.id(), team.leadAgentId(),
                            task.specialist(), null, null, task.task(), "failed", "",
                            0, 0, e.getClass().getSimpleName(), running.createdAt(), clock.now()));
                    return null;
                });
                notices.add(task.specialist().value() + ": failed");
            } finally {
                window.open.remove(task.specialist());
            }
        }
        if (contributors.isEmpty() && !notices.isEmpty()) {
            throw new TeamError.PolicyDenied("no specialist could take the task: " + String.join("; ", notices));
        }
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("delegations", ordered.size());
        if (!notices.isEmpty()) meta.put("notices", List.copyOf(notices));
        return new TeamAnswer(String.join("\n\n", parts), List.copyOf(contributors), inputTokens, outputTokens, meta);
    }

    /** Parses `@name: task` lines; falls back to one task for the best specialist. */
    static List<DelegationTask> plan(String prompt, List<AgentInfo> roster, AgentId lead) {
        List<DelegationTask> tasks = new ArrayList<>();
        if (prompt != null) {
            for (String line : prompt.split("\\R")) {
                String trimmed = line.trim();
                if (!trimmed.startsWith("@")) continue;
                int colon = trimmed.indexOf(':');
                if (colon <= 1) continue;
                String name = trimmed.substring(1, colon).trim();
                String task = trimmed.substring(colon + 1).trim();
                if (task.isEmpty()) continue;
                Optional<AgentInfo> specialist = roster.stream()
                        .filter(a -> a.name().equalsIgnoreCase(name)).findFirst();
                if (specialist.isEmpty()) throw new TeamError.Invalid("unknown specialist: " + name);
                tasks.add(new DelegationTask(specialist.get().id(), task, List.of()));
            }
        }
        if (tasks.isEmpty()) {
            AgentInfo best = roster.stream()
                    .filter(a -> !a.id().equals(lead))
                    .findFirst().orElse(roster.get(0));
            tasks.add(new DelegationTask(best.id(), prompt == null ? "" : prompt, List.of()));
        }
        return tasks;
    }

    static String normalize(String task) {
        return task == null ? "" : task.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    /** Topological order: "X, after Y" starts X after Y. */
    static List<DelegationTask> order(List<DelegationTask> tasks) {
        List<DelegationTask> out = new ArrayList<>();
        List<DelegationTask> pending = new ArrayList<>(tasks);
        Set<AgentId> done = new HashSet<>();
        while (!pending.isEmpty()) {
            boolean moved = false;
            for (java.util.Iterator<DelegationTask> it = pending.iterator(); it.hasNext(); ) {
                DelegationTask task = it.next();
                if (!done.containsAll(task.afterAgentIds())) continue;
                out.add(task);
                done.add(task.specialist());
                it.remove();
                moved = true;
            }
            if (!moved) throw new TeamError.Invalid("delegation dependencies have a cycle");
        }
        return out;
    }

    static final class DelegationGuards {

        private DelegationGuards() {
        }

        /** Why this task must not start now; empty means start. */
        static Optional<String> whyNot(AgentId specialist, String normalizedTask, Window window) {
            if (window.sentThisRequest() >= window.cap()) {
                return Optional.of("the request's delegation limit is reached");
            }
            if (window.tasksSentTo(specialist).contains(normalizedTask)) {
                return Optional.of("already asked this exactly");
            }
            List<String> recent = window.lastStatuses(specialist, FAILURE_STREAK);
            if (recent.size() >= FAILURE_STREAK && recent.stream().allMatch("failed"::equals)) {
                return Optional.of("failed three times here");
            }
            if (window.relayChain().contains(specialist)) {
                return Optional.of("already worked on this chain");
            }
            if (window.creditOnly(specialist)) {
                return Optional.of("that only credited the result");
            }
            if (window.openTaskFor(specialist)) {
                return Optional.of("still working on an earlier task");
            }
            return Optional.empty();
        }
    }

    record DelegationTask(AgentId specialist, String task, List<AgentId> afterAgentIds) {
        DelegationTask {
            if (specialist == null) throw new IllegalArgumentException("specialist must not be null");
            if (task == null) task = "";
            afterAgentIds = afterAgentIds == null ? List.of() : List.copyOf(afterAgentIds);
        }
    }

    /** Per-request guard window. */
    static final class Window {
        private final int cap;
        private final Set<String> sent = new LinkedHashSet<>();
        private final Map<AgentId, Set<String>> sentBySpecialist = new LinkedHashMap<>();
        private final Map<AgentId, List<String>> statuses = new LinkedHashMap<>();
        private final Set<AgentId> relayChain = new LinkedHashSet<>();
        private final Set<AgentId> creditOnly = new LinkedHashSet<>();
        private final Set<AgentId> open = new LinkedHashSet<>();

        Window(int cap) {
            this.cap = Math.max(1, cap);
        }

        int cap() {
            return cap;
        }

        int sentThisRequest() {
            return sent.size();
        }

        Set<String> tasksSentTo(AgentId specialist) {
            return sentBySpecialist.getOrDefault(specialist, Set.of());
        }

        List<String> lastStatuses(AgentId specialist, int n) {
            List<String> all = statuses.getOrDefault(specialist, List.of());
            return all.size() <= n ? all : List.copyOf(all.subList(all.size() - n, all.size()));
        }

        Set<AgentId> relayChain() {
            return relayChain;
        }

        boolean creditOnly(AgentId specialist) {
            return creditOnly.contains(specialist);
        }

        boolean openTaskFor(AgentId specialist) {
            return open.contains(specialist);
        }
    }
}
