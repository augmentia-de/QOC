package de.augmentia.qoc.team.api;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.ProjectId;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TeamValueObjectsTest {

    @Test
    void policyDefaultsMatchKwantLimits() {
        TeamPolicy policy = TeamPolicy.defaults();
        assertThat(policy.routingMode()).isEqualTo("auto");
        assertThat(policy.hiringMode()).isEqualTo("ask");
        assertThat(policy.autoHireCapPerDay()).isEqualTo(3);
        assertThat(policy.maxDiscussionTurns()).isEqualTo(5);
        assertThat(policy.maxTurnsPerAgent()).isEqualTo(2);
        assertThat(policy.maxDelegationsPerRequest()).isEqualTo(64);
    }

    @Test
    void policyRejectsUnknownModesAndNonPositiveLimits() {
        assertThatThrownBy(() -> new TeamPolicy("sometimes", "ask", 3, 5, 2, 64))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TeamPolicy("auto", "always", 3, 5, 2, 64))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TeamPolicy("auto", "ask", -1, 5, 2, 64))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TeamPolicy("auto", "ask", 3, 0, 2, 64))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TeamPolicy("auto", "ask", 3, 5, 0, 64))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TeamPolicy("auto", "ask", 3, 5, 2, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void policyNormalizesBlankModes() {
        TeamPolicy policy = new TeamPolicy(" ", "", 3, 5, 2, 64);
        assertThat(policy.routingMode()).isEqualTo("auto");
        assertThat(policy.hiringMode()).isEqualTo("ask");
    }

    @Test
    void specValidatesIdentityAndCopiesCollections() {
        ProjectId project = ProjectId.parse("prj_" + "a".repeat(64));
        TeamSpec spec = new TeamSpec(project, "team", null, null, null, null, null, null, null, null);
        assertThat(spec.policy()).isEqualTo(TeamPolicy.defaults());
        assertThat(spec.members()).isEmpty();
        assertThat(spec.packId().isEmpty()).isTrue();
        assertThatThrownBy(() -> new TeamSpec(null, "team", "", null, null, null, null, null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TeamSpec(project, " ", "", null, null, null, null, null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void idsRejectBlankValues() {
        assertThatThrownBy(() -> new TeamId(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CreationId("")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HireId(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new IdempotencyKey("x".repeat(201)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void creationRejectsUnknownStatus() {
        TeamId team = new TeamId("t");
        TeamResult result = new TeamResult(team, List.of(), List.of(), List.of(), new CreationId("c"));
        assertThatThrownBy(() -> new TeamCreation(new CreationId("c"), team, "sha", result,
                "weird", Instant.EPOCH, Instant.EPOCH))
                .isInstanceOf(IllegalArgumentException.class);
        TeamCreation creation = new TeamCreation(new CreationId("c"), team, "sha", result,
                "applied", Instant.EPOCH, Instant.EPOCH);
        assertThat(creation.status()).isEqualTo("applied");
    }

    @Test
    void previewOkOnlyWithoutErrors() {
        TeamPreview preview = new TeamPreview("sha", List.of(), List.of(), List.of(),
                List.of("warning"), List.of(), false, "");
        assertThat(preview.ok()).isTrue();
        assertThat(preview.warnings()).containsExactly("warning");
        TeamPreview broken = new TeamPreview("sha", null, null, null, null,
                List.of("error"), false, null);
        assertThat(broken.ok()).isFalse();
        assertThat(broken.approvalReason()).isEmpty();
    }

    @Test
    void memberAndAnswerNormalizeNulls() {
        AgentId agent = AgentId.create();
        TeamMember member = new TeamMember(agent, null, false);
        assertThat(member.role()).isEmpty();
        TeamAnswer answer = new TeamAnswer(null, null, -1, -1, null);
        assertThat(answer.text()).isEmpty();
        assertThat(answer.inputTokens()).isZero();
        assertThat(answer.meta()).isEmpty();
        assertThatThrownBy(() -> new TeamMember(null, "", false))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void planRecordsAcceptMapsAndDefaults() {
        PlannedAgent agent = new PlannedAgent(null, null, null, null, null, null);
        assertThat(agent.model()).isEqualTo("auto");
        assertThat(agent.tools()).isEmpty();
        CollaborationHint hint = new CollaborationHint(CollaborationHint.Kind.DIRECT, null, null);
        assertThat(hint.suggestedSpeakers()).isEmpty();
        assertThat(hint.reason()).isEmpty();
        HireProposal proposal = new HireProposal("n", null, null, null, null, null, null);
        assertThat(proposal.evidence()).isEmpty();
        assertThat(proposal.model()).isEqualTo("auto");
        assertThatThrownBy(() -> new HireProposal(" ", "", "", "", null, "", null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void optionalPackIdIsPreserved() {
        ProjectId project = ProjectId.parse("prj_" + "b".repeat(64));
        TeamSpec spec = new TeamSpec(project, "n", "d", Option.some("pack"),
                List.of(), Map.of(), Map.of(), TeamPolicy.defaults(), "hint", null);
        assertThat(spec.packId().orElse("")).isEqualTo("pack");
    }
}
