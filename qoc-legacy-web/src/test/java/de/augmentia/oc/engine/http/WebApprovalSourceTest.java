package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.model.ApprovalResult;
import de.augmentia.oc.engine.core.model.PermissionRequestId;
import de.augmentia.oc.engine.core.model.SessionId;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WebApprovalSourceTest {

    @Test
    void asyncRequestPausesAndConsumesTheDecisionOnResume() {
        WebApprovalSource source = new WebApprovalSource();
        source.storageKind = "memory";
        source.timeoutSeconds = 300;

        SessionId session = SessionId.create();
        PermissionRequestId request = PermissionRequestId.create();

        ApprovalResult first = source.requestAsync(request, session, "shell", "ls", null);
        assertInstanceOf(ApprovalResult.Paused.class, first);
        assertTrue(source.hasPending(session.value(), request.value()));
        assertTrue(source.pending(session.value()).stream()
                .anyMatch(p -> p.id().equals(request.value())));

        assertTrue(source.resolve(session.value(), request.value(), new ApprovalResult.Approved()));
        assertFalse(source.hasPending(session.value(), request.value()));

        ApprovalResult resumed = source.requestAsync(request, session, "shell", "ls", null);
        assertInstanceOf(ApprovalResult.Approved.class, resumed);
    }

    @Test
    void asyncDenialIsReturnedWithFeedback() {
        WebApprovalSource source = new WebApprovalSource();
        source.storageKind = "memory";

        SessionId session = SessionId.create();
        PermissionRequestId request = PermissionRequestId.create();

        assertInstanceOf(ApprovalResult.Paused.class,
                source.requestAsync(request, session, "shell", "rm -rf /", null));
        assertTrue(source.resolve(session.value(), request.value(),
                new ApprovalResult.Denied(de.augmentia.oc.engine.core.model.Option.some("not allowed"))));

        ApprovalResult resumed = source.requestAsync(request, session, "shell", "rm -rf /", null);
        assertInstanceOf(ApprovalResult.Denied.class, resumed);
        assertTrue(((ApprovalResult.Denied) resumed).feedback()
                .orElseThrow().contains("not allowed"));
    }
}
