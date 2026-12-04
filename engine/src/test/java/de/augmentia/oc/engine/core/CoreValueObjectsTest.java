package de.augmentia.oc.engine.core;

import de.augmentia.oc.engine.core.eval.VerifyAction;
import de.augmentia.oc.engine.core.eval.VerifyCondition;
import de.augmentia.oc.engine.core.eval.VerifyRule;
import de.augmentia.oc.engine.core.port.runtime.AgentAuthoringPort;
import de.augmentia.oc.engine.core.port.world.EmailClient;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CoreValueObjectsTest {

    @Test
    void emailRecordsKeepTheirData() {
        var folder = new EmailClient.FolderInfo("INBOX", 3, 1);
        var summary = new EmailClient.MessageSummary("1", "a@b.c", "subject", "2026-01-01", false, true, "snippet");
        var attachment = new EmailClient.Attachment("a.txt", "text/plain", 12, "eA==");
        var detail = new EmailClient.MessageDetail("1", "a@b.c", List.of("to@b.c"), List.of(),
                "subject", "2026-01-01", "text", "<p>html</p>", List.of(attachment));
        var outgoing = new EmailClient.Outgoing("to@b.c", List.of(), List.of(), "subject",
                "body", false, List.of());
        var move = new EmailClient.MoveRequest(null, null, null, true, false);

        assertThat(folder.name()).isEqualTo("INBOX");
        assertThat(summary.flagged()).isTrue();
        assertThat(detail.attachments()).containsExactly(attachment);
        assertThat(outgoing.html()).isFalse();
        assertThat(move.folder()).isEqualTo("INBOX");
        assertThat(EmailClient.MoveResult.ok("1", "Archive").moved()).isTrue();
        assertThat(EmailClient.MoveResult.failed("1", "Archive", "x").error()).isEqualTo("x");
    }

    @Test
    void agentAuthoringRecordsApplyDefaults() {
        var skills = new AgentAuthoringPort.AgentSkills(true, null, null, 0, null);
        var definition = new AgentAuthoringPort.AgentDefinition("name", "system", false,
                "all", 10, null, null, skills);

        assertThat(skills.allow()).isEmpty();
        assertThat(skills.prompt()).isEqualTo("top-k");
        assertThat(definition.toolAllow()).containsExactly("*");
        assertThat(definition.toolDeny()).isEmpty();
        assertThat(new AgentAuthoringPort.AgentInfo("id", "name", false).name()).isEqualTo("name");
    }

    @Test
    void provenanceRecordsApplyDefaults() {
        var block = new de.augmentia.oc.engine.core.model.ContextBlockRef("system", null, null);
        var source = new de.augmentia.oc.engine.core.model.SourceRef("file:///a", null, null);
        var retired = new de.augmentia.oc.engine.core.model.RetiredFact("fact", null, null, null);

        assertThat(block.id()).isEmpty();
        assertThat(block.source()).isEmpty();
        assertThat(source.hash()).isEmpty();
        assertThat(source.mimeType()).isEmpty();
        assertThat(retired.reason()).isEmpty();
        assertThat(retired.supersededBy()).isEmpty();
        assertThat(retired.retiredAt()).isNotNull();
    }

    @Test
    void verifyRulesHandleAllConditionTypes() {
        VerifyCondition called = new VerifyCondition.ToolCalled("run_tests");
        VerifyCondition calledWith = new VerifyCondition.ToolCalledWith("write", "src/.*");
        VerifyCondition any = new VerifyCondition.AnyOf(List.of(called, calledWith));
        VerifyCondition all = new VerifyCondition.AllOf(List.of(any, called));

        VerifyRule rule = new VerifyRule(null, all, null);

        assertThat(rule.name()).isEqualTo("unnamed");
        assertThat(rule.onFail()).isEqualTo(VerifyAction.CONTINUE);
        assertThat(rule.condition()).isEqualTo(all);
    }
}
