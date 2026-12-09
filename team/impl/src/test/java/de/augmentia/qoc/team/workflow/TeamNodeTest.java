package de.augmentia.qoc.team.workflow;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.qoc.team.api.TeamFacade;
import de.augmentia.qoc.team.app.TeamFacadeFactory;
import de.augmentia.qoc.team.app.TeamTestSupport;
import de.augmentia.qoc.team.api.CreationId;
import de.augmentia.qoc.team.api.TeamError;
import de.augmentia.qoc.team.api.TeamId;
import de.augmentia.qoc.team.api.TeamMember;
import de.augmentia.qoc.team.api.TeamPolicy;
import de.augmentia.qoc.team.api.TeamResult;
import de.augmentia.qoc.team.api.TeamSpec;
import de.augmentia.qoc.team.store.TeamStore;
import de.augmentia.qoc.workflowrunner.model.GlobalStatus;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.registry.NodeContributor;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;
import de.augmentia.qoc.workflowrunner.runner.NodeCallContext;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatcher;
import de.augmentia.qoc.workflowrunner.runner.NodeHandler;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class TeamNodeTest {

    private final TeamTestSupport.MutableClock clock = new TeamTestSupport.MutableClock();
    private final TeamStore store = de.augmentia.qoc.team.adapter.TeamStoreFactory.inMemory(clock);
    private final TeamTestSupport.FakeDirectory directory = new TeamTestSupport.FakeDirectory();
    private final TeamTestSupport.FakeSessions sessions = new TeamTestSupport.FakeSessions();
    private final TeamFacade facade = TeamFacadeFactory.create(store, directory, sessions,
            new TeamTestSupport.FakeMessages(), new TeamTestSupport.RecordingSink(), clock, () -> true);

    private Map<String, NodeHandler> handlers() {
        NodeContributor contributor = TeamNodeFactory.contributor(facade, () -> true);
        Map<String, NodeHandler> handlers = new LinkedHashMap<>();
        NodeDispatcher dispatcher = new NodeDispatcher() {
            @Override
            public NodeResult dispatch(WorkflowDefinition.Node node, WorkflowDefinition def,
                                       WorkflowContext ctx, String input) {
                throw new UnsupportedOperationException();
            }

            @Override
            public void registerHandler(String type, NodeHandler handler) {
                handlers.put(type, handler);
            }
        };
        contributor.register(NodeRegistry.empty(), dispatcher);
        return handlers;
    }

    private WorkflowDefinition.Node applyNode(String key, Map<String, Object> args) {
        WorkflowDefinition.NodeData data = new WorkflowDefinition.NodeData(
                "Apply", "", false, "human", 3, "", List.of(), "all", null, List.of(),
                "", "", null, "", "", args, null);
        return new WorkflowDefinition.Node("apply", TeamNodeDescriptors.TEAM_APPLY,
                new WorkflowDefinition.Point(0, 0), data);
    }

    @Test
    void applyNodeCreatesTeamAndIsIdempotentPerRunNode() {
        AgentId lead = directory.add("lead");
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("project_id", TeamTestSupport.project().value());
        args.put("name", "Workflow Team");
        args.put("members", List.of(Map.of("agent_id", lead.value(), "role", "lead", "lead", true)));
        WorkflowContext ctx = new WorkflowContext();
        WorkflowDefinition.Node node = applyNode("run:1:apply", args);
        NodeCallContext call = new NodeCallContext(Principal.anonymous(), SessionId.create(),
                "run-1", "apply", "run:run-1:apply");

        NodeResult first = handlers().get(TeamNodeDescriptors.TEAM_APPLY)
                .handle(node, null, ctx, "", call);
        NodeResult second = handlers().get(TeamNodeDescriptors.TEAM_APPLY)
                .handle(node, null, ctx, "", call);

        assertThat(first.status()).isEqualTo(NodeResult.Status.COMPLETED);
        assertThat(second.structured().get("team_id")).isEqualTo(first.structured().get("team_id"));
        assertThat(store.list(TeamTestSupport.project())).hasSize(1);
        assertThat(handlers().get(TeamNodeDescriptors.TEAM_APPLY)
                .handle(node, null, ctx, "", new NodeCallContext(Principal.anonymous(), null,
                        "", "apply", "missing-context")))
                .isNotNull();
    }

    @Test
    void contextlessCallIsRetryableAndNotExecuted() {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("project_id", TeamTestSupport.project().value());
        args.put("name", "Nope");
        WorkflowDefinition.Node node = applyNode("x", args);
        NodeResult result = handlers().get(TeamNodeDescriptors.TEAM_APPLY)
                .handle(node, null, new WorkflowContext(), "plain");
        assertThat(result.status()).isEqualTo(NodeResult.Status.FAILED);
        assertThat(result.errorFingerprint()).isEqualTo("TEAM_NODE_CONTEXT_MISSING");
    }

    @Test
    void invalidSpecMapsToPolicyRejectedNotRetryable() {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("project_id", "not-a-project");
        args.put("name", "Nope");
        NodeCallContext call = new NodeCallContext(Principal.anonymous(), null, "r", "n", "idem");
        NodeResult result = handlers().get(TeamNodeDescriptors.TEAM_APPLY)
                .handle(applyNode("x", args), null, new WorkflowContext(), "", call);
        assertThat(result.status()).isEqualTo(NodeResult.Status.FAILED);
        assertThat(result.globalStatus()).isEqualTo(GlobalStatus.POLICY_REJECTED);
    }

    @Test
    void descriptorRegistryContainsAllTeamNodes() {
        var registry = TeamNodeFactory.registry();
        assertThat(registry.size()).isEqualTo(4);
        assertThat(registry.contains("team_apply")).isTrue();
        assertThat(TeamNodeFactory.registryContributor(() -> false).registry().size()).isZero();
        assertThat(TeamNodeFactory.registryContributor(() -> true).registry().size()).isEqualTo(4);
    }

    @Test
    void discussNodeReturnsAnswerText() {
        AgentId lead = directory.add("lead");
        TeamSpec spec = new TeamSpec(TeamTestSupport.project(), "T", "", null,
                List.of(new TeamMember(lead, "lead", true)), null, null,
                TeamPolicy.defaults(), "", false);
        TeamResult result = facade.apply(spec, null, TeamTestSupport.OWNER);
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("team_id", result.teamId().value());
        args.put("prompt", "how are tests run?");
        WorkflowDefinition.NodeData data = new WorkflowDefinition.NodeData(
                "Discuss", "", false, "human", 3, "", List.of(), "all", null, List.of(),
                "", "", null, "", "", args, null);
        WorkflowDefinition.Node node = new WorkflowDefinition.Node("discuss",
                TeamNodeDescriptors.TEAM_DISCUSS, new WorkflowDefinition.Point(0, 0), data);
        NodeResult answer = handlers().get(TeamNodeDescriptors.TEAM_DISCUSS)
                .handle(node, null, new WorkflowContext(), "",
                        new NodeCallContext(TeamTestSupport.OWNER, null, "r", "d", "idem"));
        assertThat(answer.status()).isEqualTo(NodeResult.Status.COMPLETED);
        assertThat(answer.text()).contains("answer");
    }

    @Test
    void applyNodeCreatesPackAgentsFromClasspath() {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("project_id", TeamTestSupport.project().value());
        args.put("name", "Pack Team");
        args.put("pack_id", "coding-team");
        NodeCallContext call = new NodeCallContext(TeamTestSupport.OWNER, null, "r", "pack", "idem-pack");
        NodeResult result = handlers().get(TeamNodeDescriptors.TEAM_APPLY)
                .handle(applyNode("p", args), null, new WorkflowContext(), "", call);
        assertThat(result.status()).isEqualTo(NodeResult.Status.COMPLETED);
        assertThat((List<?>) result.structured().get("agent_ids")).hasSize(3);
    }

    @Test
    void delegateNodeRunsSpecialist() {
        AgentId lead = directory.add("Lead");
        AgentId tester = directory.add("Tester");
        TeamSpec spec = new TeamSpec(TeamTestSupport.project(), "T", "", null,
                List.of(new TeamMember(lead, "lead", true), new TeamMember(tester, "testing", false)),
                null, null, TeamPolicy.defaults(), "", false);
        TeamResult created = facade.apply(spec, null, TeamTestSupport.OWNER);
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("team_id", created.teamId().value());
        args.put("prompt", "@Tester: run the tests");
        WorkflowDefinition.NodeData data = new WorkflowDefinition.NodeData(
                "Delegate", "", false, "human", 3, "", List.of(), "all", null, List.of(),
                "", "", null, "", "", args, null);
        WorkflowDefinition.Node node = new WorkflowDefinition.Node("delegate",
                TeamNodeDescriptors.TEAM_DELEGATE, new WorkflowDefinition.Point(0, 0), data);
        NodeResult result = handlers().get(TeamNodeDescriptors.TEAM_DELEGATE)
                .handle(node, null, new WorkflowContext(), "",
                        new NodeCallContext(TeamTestSupport.OWNER, null, "r", "d", "idem"));
        assertThat(result.status()).isEqualTo(NodeResult.Status.COMPLETED);
        assertThat(result.structured().get("contributors")).asList().contains(tester.value());
    }

    @Test
    void hireNodePausesWhenPolicyAsks() {
        AgentId lead = directory.add("Lead");
        TeamSpec spec = new TeamSpec(TeamTestSupport.project(), "T", "", null,
                List.of(new TeamMember(lead, "lead", true)), null, null,
                TeamPolicy.defaults(), "", false);
        TeamResult created = facade.apply(spec, null, TeamTestSupport.OWNER);
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("team_id", created.teamId().value());
        args.put("name", "DbExpert");
        args.put("role", "database");
        args.put("instructions", "migrations");
        args.put("evidence", Map.of("basis", "specialist", "needs", List.of("tools"),
                "gap", "the team has no database migration expert at all"));
        WorkflowDefinition.NodeData data = new WorkflowDefinition.NodeData(
                "Hire", "", false, "human", 3, "", List.of(), "all", null, List.of(),
                "", "", null, "", "", args, null);
        WorkflowDefinition.Node node = new WorkflowDefinition.Node("hire",
                TeamNodeDescriptors.TEAM_HIRE, new WorkflowDefinition.Point(0, 0), data);
        NodeResult result = handlers().get(TeamNodeDescriptors.TEAM_HIRE)
                .handle(node, null, new WorkflowContext(), "",
                        new NodeCallContext(TeamTestSupport.OWNER, null, "r", "h", "idem"));
        assertThat(result.status()).isEqualTo(NodeResult.Status.PAUSED);
        assertThat(result.globalStatus()).isEqualTo(GlobalStatus.AWAITING_APPROVAL);
    }

    @Test
    void missingTeamIdMapsToPolicyRejected() {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("prompt", "hello");
        WorkflowDefinition.NodeData data = new WorkflowDefinition.NodeData(
                "Discuss", "", false, "human", 3, "", List.of(), "all", null, List.of(),
                "", "", null, "", "", args, null);
        WorkflowDefinition.Node node = new WorkflowDefinition.Node("d",
                TeamNodeDescriptors.TEAM_DISCUSS, new WorkflowDefinition.Point(0, 0), data);
        NodeResult result = handlers().get(TeamNodeDescriptors.TEAM_DISCUSS)
                .handle(node, null, new WorkflowContext(), "",
                        new NodeCallContext(TeamTestSupport.OWNER, null, "r", "d", "idem"));
        assertThat(result.globalStatus()).isEqualTo(GlobalStatus.POLICY_REJECTED);
    }
}
