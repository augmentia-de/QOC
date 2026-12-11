package de.augmentia.oc.engine.core.contract.permission;

import de.augmentia.oc.engine.core.model.CallId;
import de.augmentia.oc.engine.core.model.MessageId;
import de.augmentia.oc.engine.core.model.PermissionRequestId;
import de.augmentia.oc.engine.core.model.SessionId;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PermissionGateTest {

    @Test
    void allowAllAcceptsEveryRequest() {
        PermissionRequest request = request();

        assertThatCode(() -> PermissionGate.allowAll().assertAllowed(request))
                .doesNotThrowAnyException();
    }

    @Test
    void denyAllRejectsWithPermissionDenied() {
        PermissionRequest request = request();

        assertThatThrownBy(() -> PermissionGate.denyAll().assertAllowed(request))
                .isInstanceOf(PermissionDenied.class)
                .satisfies(error -> org.assertj.core.api.Assertions
                        .assertThat(((PermissionDenied) error).request())
                        .isSameAs(request));
    }

    private static PermissionRequest request() {
        return new PermissionRequest(
                PermissionRequestId.create(),
                SessionId.create(),
                "tool.execute",
                List.of("read"),
                List.of(),
                Map.of(),
                new PermissionRequest.InvocationSource(
                        "test", MessageId.create(), CallId.create()),
                "test request");
    }
}
