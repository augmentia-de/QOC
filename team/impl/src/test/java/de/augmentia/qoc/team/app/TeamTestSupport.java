package de.augmentia.qoc.team.app;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.MessageId;
import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.oc.engine.core.model.ProjectId;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.qoc.team.port.AgentDirectory;
import de.augmentia.qoc.team.port.AgentInfo;
import de.augmentia.qoc.team.port.Clock;
import de.augmentia.qoc.team.port.MessageDirectory;
import de.augmentia.qoc.team.port.NewAgent;
import de.augmentia.qoc.team.port.SessionGateway;
import de.augmentia.qoc.team.port.SessionOptions;
import de.augmentia.qoc.team.port.SessionResult;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

/** Small fakes shared by the team tests. */
public final class TeamTestSupport {

    public static final Principal OWNER = new Principal("owner", "owner", List.of("owner"), List.of(),
            Map.of(), null);

    private TeamTestSupport() {
    }

    public static ProjectId project() {
        return ProjectId.parse("prj_" + "a".repeat(64));
    }

    /** A valid two-agent pack source for provisioning tests. */
    public static de.augmentia.qoc.team.store.TeamPackSource packs() {
        java.util.Map<String, Object> lead = new java.util.LinkedHashMap<>();
        lead.put("slot", "lead");
        lead.put("lead", true);
        lead.put("name", "PackLead");
        lead.put("role", "lead");
        lead.put("model", "auto");
        java.util.Map<String, Object> dev = new java.util.LinkedHashMap<>();
        dev.put("slot", "dev");
        dev.put("lead", false);
        dev.put("name", "PackDev");
        dev.put("role", "dev");
        dev.put("model", "auto");
        java.util.Map<String, Object> raw = new java.util.LinkedHashMap<>();
        raw.put("id", "test-pack");
        raw.put("agents", java.util.List.of(lead, dev));
        var pack = de.augmentia.qoc.team.adapter.PackJsonAccess.parse(raw);
        return new de.augmentia.qoc.team.store.TeamPackSource() {
            @Override
            public java.util.Optional<de.augmentia.qoc.team.domain.TeamPack> find(String id) {
                return "test-pack".equals(id) ? java.util.Optional.of(pack) : java.util.Optional.empty();
            }

            @Override
            public java.util.List<String> ids() {
                return java.util.List.of("test-pack");
            }
        };
    }

    public static final class MutableClock implements Clock {
        private Instant now = Instant.parse("2026-12-08T10:00:00Z");

        @Override
        public Instant now() {
            return now;
        }

        public void advance(java.time.Duration duration) {
            now = now.plus(duration);
        }
    }

    public static final class FakeDirectory implements AgentDirectory {
        final Map<String, AgentInfo> agents = new LinkedHashMap<>();
        final List<AgentId> removed = new ArrayList<>();
        final List<NewAgent> created = new ArrayList<>();
        int failOnCreate = -1;
        boolean mayCreate = true;
        boolean hasNewWork;

        public AgentId add(String name) {
            AgentId id = AgentId.create();
            agents.put(id.value(), new AgentInfo(id, name, "role", List.of("read"), false));
            return id;
        }

        @Override
        public Optional<AgentInfo> find(AgentId id) {
            return Optional.ofNullable(agents.get(id.value()));
        }

        @Override
        public List<AgentInfo> list(ProjectId project) {
            return List.copyOf(agents.values());
        }

        @Override
        public boolean mayUse(AgentId id, Principal principal, ProjectId project) {
            return agents.containsKey(id.value());
        }

        @Override
        public boolean mayCreateTeam(ProjectId project, Principal principal) {
            return mayCreate;
        }

        @Override
        public boolean exists(ProjectId project, String name) {
            return agents.values().stream().anyMatch(a -> a.name().equals(name));
        }

        @Override
        public AgentId create(NewAgent agent, Principal principal) {
            if (failOnCreate == created.size()) {
                throw new IllegalStateException("create failed");
            }
            created.add(agent);
            return add(agent.name());
        }

        @Override
        public boolean remove(AgentId id, Principal principal) {
            agents.remove(id.value());
            removed.add(id);
            return true;
        }

        @Override
        public boolean hasNewWork(AgentId id, Instant since) {
            return hasNewWork;
        }
    }

    public static class FakeSessions implements SessionGateway {
        final List<String> prompts = new ArrayList<>();
        Function<String, String> responder = prompt -> "answer";

        @Override
        public SessionId createSession(AgentId agent, SessionOptions options, Principal principal) {
            return SessionId.create();
        }

        @Override
        public SessionResult run(AgentId agent, String prompt, SessionOptions options,
                                 Principal principal) {
            prompts.add(prompt);
            String text = responder.apply(prompt);
            return new SessionResult(text, SessionId.create(), 2, 3);
        }

        @Override
        public SessionResult runChild(SessionId parent, AgentId child, String prompt,
                                      SessionOptions options, Principal principal) {
            return run(child, prompt, options, principal);
        }

        @Override
        public boolean mayAccess(SessionId session, Principal principal) {
            return session != null;
        }
    }

    public static final class FakeMessages implements MessageDirectory {
        final AtomicBoolean person = new AtomicBoolean(true);

        @Override
        public boolean isPersonMessage(MessageId id, ProjectId project) {
            return person.get();
        }
    }

    public static final class RecordingSink implements de.augmentia.qoc.team.port.TeamEventSink {
        final List<String> events = new ArrayList<>();

        @Override
        public void emit(String type, Map<String, Object> data) {
            events.add(type);
        }
    }
}
