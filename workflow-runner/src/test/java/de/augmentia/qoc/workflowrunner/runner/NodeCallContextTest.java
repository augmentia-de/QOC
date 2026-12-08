package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.oc.engine.core.model.SessionId;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class NodeCallContextTest {

    @Test
    void buildsIdempotencyKeyFromRunAndNode() {
        SessionId session = SessionId.create();
        WorkflowContext ctx = new WorkflowContext();
        NodeCallContext call = NodeCallContext.of(Principal.anonymous(), session.value(), "run-1",
                "node-a", ctx);
        assertThat(call.sessionId()).isEqualTo(session);
        assertThat(call.runId()).isEqualTo("run-1");
        assertThat(call.idempotencyKey()).isEqualTo("run:run-1:node-a");
    }

    @Test
    void fallsBackToJournaledStartTimeWithoutRunId() {
        SessionId session = SessionId.create();
        WorkflowContext ctx = new WorkflowContext();
        ctx.setState("startedAtMillis", 1234L);
        NodeCallContext call = NodeCallContext.of(Principal.anonymous(), session.value(), "",
                "node-a", ctx);
        assertThat(call.idempotencyKey()).endsWith(":node-a");
        assertThat(call.idempotencyKey()).contains("1234");
        assertThat(call.idempotencyKey()).startsWith("ctx:" + session.value());
    }

    @Test
    void toleratesMissingValues() {
        NodeCallContext call = NodeCallContext.of(null, null, null, null, null);
        assertThat(call.principal().id()).isEqualTo("anonymous");
        assertThat(call.sessionId()).isNull();
        assertThat(call.idempotencyKey()).isNotBlank();
    }
}
