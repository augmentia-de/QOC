package de.augmentia.qoc.workflowrunner.runner;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkflowRunControlTest {

    @Test
    void terminateTreeCascadesToAllDescendants() {
        WorkflowRunControl control = new WorkflowRunControl();
        control.register("parent", "", "parent");
        control.register("child-a", "parent", "child-a");
        control.register("child-b", "parent", "child-b");
        control.register("grandchild", "child-a", "grandchild");

        Set<String> affected = control.terminateTree("parent");

        assertEquals(Set.of("parent", "child-a", "child-b", "grandchild"), affected);
        assertTrue(control.isTerminated("parent"));
        assertTrue(control.isTerminated("child-a"));
        assertTrue(control.isTerminated("child-b"));
        assertTrue(control.isTerminated("grandchild"));
    }

    @Test
    void terminateSingleRunLeavesSiblingsAlive() {
        WorkflowRunControl control = new WorkflowRunControl();
        control.register("parent", "", "parent");
        control.register("child-a", "parent", "child-a");
        control.register("child-b", "parent", "child-b");

        control.terminateTree("child-a");

        assertTrue(control.isTerminated("child-a"));
        assertFalse(control.isTerminated("child-b"));
        assertFalse(control.isTerminated("parent"));
    }

    @Test
    void registrationPreservesAnEarlierTermination() {
        WorkflowRunControl control = new WorkflowRunControl();
        control.register("run", "", "run");
        control.terminate("run");

        // A late registration (e.g. resume) must not clear the stop flag.
        control.register("run", "parent", "run");

        assertTrue(control.isTerminated("run"));
        assertEquals("parent", control.parent("run"));
    }

    @Test
    void terminateIsIdempotent() {
        WorkflowRunControl control = new WorkflowRunControl();
        control.register("run", "", "run");

        assertTrue(control.terminate("run"));
        assertFalse(control.terminate("run"));
    }

    @Test
    void activationAllowsExactlyOneConcurrentOwner() {
        WorkflowRunControl control = new WorkflowRunControl();

        assertTrue(control.tryActivate("run"));
        assertTrue(control.isActive("run"));
        assertFalse(control.tryActivate("run"));

        control.deactivate("run");

        assertFalse(control.isActive("run"));
        assertTrue(control.tryActivate("run"));
    }

    @Test
    void clearRemovesActiveExecutionSlots() {
        WorkflowRunControl control = new WorkflowRunControl();
        control.tryActivate("run");

        control.clear();

        assertFalse(control.isActive("run"));
        assertTrue(control.tryActivate("run"));
    }
}
