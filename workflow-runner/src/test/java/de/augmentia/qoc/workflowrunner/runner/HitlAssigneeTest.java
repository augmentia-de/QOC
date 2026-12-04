package de.augmentia.qoc.workflowrunner.runner;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HitlAssigneeTest {

    @Test
    void openAssigneesAllowEveryoneWithRunAccess() {
        for (String assignee : List.of("", "human", "any", "*", "operator")) {
            assertTrue(HitlAssignee.allowed(assignee, null, List.of()), assignee);
            assertTrue(HitlAssignee.allowed(assignee, "alice", List.of()), assignee);
        }
    }

    @Test
    void userAndRoleAssignmentsAreEnforced() {
        assertTrue(HitlAssignee.allowed("alice", "alice", List.of()));
        assertFalse(HitlAssignee.allowed("alice", "bob", List.of()));
        assertTrue(HitlAssignee.allowed("user:alice", "alice", List.of()));
        assertTrue(HitlAssignee.allowed("role:qa", "bob", List.of("qa")));
        assertFalse(HitlAssignee.allowed("role:qa", "bob", List.of("dev")));
        assertTrue(HitlAssignee.allowed("role:qa", "root", List.of("admin")));
        assertFalse(HitlAssignee.allowed("alice", null, List.of()));
    }
}
