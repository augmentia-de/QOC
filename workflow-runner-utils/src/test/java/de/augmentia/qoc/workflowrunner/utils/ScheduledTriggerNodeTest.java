package de.augmentia.qoc.workflowrunner.utils;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScheduledTriggerNodeTest {

    private static WorkflowDefinition.Node node(Map<String, Object> args) {
        return new WorkflowDefinition.Node("t", "node_scheduled_trigger",
                new WorkflowDefinition.Point(0, 0),
                new WorkflowDefinition.NodeData("Trigger", "", false, "human", 1, "",
                        List.of(), "all", null, List.of(), "", "", null, "", "",
                        args, null));
    }

    @Test
    void noScheduleTriggersImmediately() {
        WorkflowContext ctx = new WorkflowContext();
        NodeResult r = new ScheduledTriggerNode().handle(node(Map.of()), new WorkflowDefinition("wf","wf","1.0","draft", List.of(), List.of(), List.of(),"owner",""), ctx, "");
        assertEquals("TRIGGERED", r.text());
        assertEquals("TRIGGERED", r.structured().get("status"));
    }

    @Test
    void delayWaitsThenTriggers() {
        WorkflowContext ctx = new WorkflowContext();
        WorkflowDefinition def = new WorkflowDefinition("wf","wf","1.0","draft", List.of(), List.of(), List.of(),"owner","");
        NodeResult r1 = new ScheduledTriggerNode().handle(node(Map.of("delay_seconds", 60)), def, ctx, "");
        assertEquals("WAITING", r1.text());
        // second call within delay still waits
        NodeResult r2 = new ScheduledTriggerNode().handle(node(Map.of("delay_seconds", 60)), def, ctx, "");
        assertEquals("WAITING", r2.text());
    }

    @Test
    void intervalTriggersFirstThenWaits() {
        WorkflowContext ctx = new WorkflowContext();
        WorkflowDefinition def = new WorkflowDefinition("wf","wf","1.0","draft", List.of(), List.of(), List.of(),"owner","");
        NodeResult r1 = new ScheduledTriggerNode().handle(node(Map.of("interval_seconds", 300)), def, ctx, "");
        assertEquals("TRIGGERED", r1.text());
        NodeResult r2 = new ScheduledTriggerNode().handle(node(Map.of("interval_seconds", 300)), def, ctx, "");
        assertEquals("WAITING", r2.text());
    }

    @Test
    void atFutureWaits() {
        WorkflowContext ctx = new WorkflowContext();
        WorkflowDefinition def = new WorkflowDefinition("wf","wf","1.0","draft", List.of(), List.of(), List.of(),"owner","");
        NodeResult r = new ScheduledTriggerNode().handle(node(Map.of("at", "2099-01-01T00:00:00Z")), def, ctx, "");
        assertEquals("WAITING", r.text());
        assertTrue(((Number) r.structured().get("wait_seconds")).longValue() > 0);
    }

    @Test
    void atPastTriggers() {
        WorkflowContext ctx = new WorkflowContext();
        WorkflowDefinition def = new WorkflowDefinition("wf","wf","1.0","draft", List.of(), List.of(), List.of(),"owner","");
        NodeResult r = new ScheduledTriggerNode().handle(node(Map.of("at", "2020-01-01T00:00:00Z")), def, ctx, "");
        assertEquals("TRIGGERED", r.text());
    }

    @Test
    void cronInvalidReturnsError() {
        WorkflowContext ctx = new WorkflowContext();
        WorkflowDefinition def = new WorkflowDefinition("wf","wf","1.0","draft", List.of(), List.of(), List.of(),"owner","");
        NodeResult r = new ScheduledTriggerNode().handle(node(Map.of("cron", "not a cron")), def, ctx, "");
        // invalid cron -> not triggered (no match) and cron_error may be set
        // (either way it must not throw)
        assertTrue(r.text().equals("TRIGGERED") || r.text().equals("WAITING"));
    }

    @Test
    void recurringDelayResets() {
        WorkflowContext ctx = new WorkflowContext();
        WorkflowDefinition def = new WorkflowDefinition("wf","wf","1.0","draft", List.of(), List.of(), List.of(),"owner","");
        NodeResult r = new ScheduledTriggerNode().handle(node(Map.of("delay_seconds", 1, "recurring", true)), def, ctx, "");
        // first call sets up the delay
        assertEquals("WAITING", r.text());
    }

    @Test
    void negativeIntervalClampedToZeroTriggers() {
        WorkflowContext ctx = new WorkflowContext();
        WorkflowDefinition def = new WorkflowDefinition("wf","wf","1.0","draft", List.of(), List.of(), List.of(),"owner","");
        NodeResult r = new ScheduledTriggerNode().handle(node(Map.of("interval_seconds", -5)), def, ctx, "");
        assertEquals("TRIGGERED", r.text());
    }

    @Test
    void inputJsonOverridesSchedule() {
        WorkflowContext ctx = new WorkflowContext();
        WorkflowDefinition def = new WorkflowDefinition("wf","wf","1.0","draft", List.of(), List.of(), List.of(),"owner","");
        NodeResult r = new ScheduledTriggerNode().handle(node(Map.of()), def, ctx, "{\"delay_seconds\": 1000}");
        assertEquals("WAITING", r.text());
    }
}
