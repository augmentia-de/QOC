package de.augmentia.oc.engine.runtime.guardrail;

import de.augmentia.oc.engine.core.contract.hook.HookContexts;
import de.augmentia.oc.engine.core.contract.hook.HookResult;
import de.augmentia.oc.engine.core.contract.provider.ModelContent;
import de.augmentia.oc.engine.core.contract.provider.ModelEvent;
import de.augmentia.oc.engine.core.contract.provider.ModelMessage;
import de.augmentia.oc.engine.core.contract.provider.ModelRequest;
import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.ModelId;
import de.augmentia.oc.engine.core.model.ModelRef;
import de.augmentia.oc.engine.core.model.ProviderId;
import de.augmentia.oc.engine.core.model.SessionId;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PiiRedactionHookTest {

    private final PiiRedactionHook hook = new PiiRedactionHook();

    @Test
    void redactsEmailInSystemAndMessages() {
        ModelRequest request = new ModelRequest(ModelRef.of(ProviderId.create(), ModelId.create()),
                List.of("contact a@b.com"), List.of(new ModelMessage.User(List.of(
                new ModelContent.Text("mail me at a@b.com or +49 30 1234567")))),
                List.of(), null, null, null, null, null);

        HookResult result = hook.beforeModelCall(new HookContexts.BeforeModelCall(
                SessionId.create(), AgentId.create(), request));

        ModelRequest redacted = ((HookResult.Replace<ModelRequest>) result).value();
        assertThat(redacted.system()).containsExactly("contact [REDACTED]");
        assertThat(((ModelContent.Text) ((ModelMessage.User) redacted.messages().getFirst())
                .content().getFirst()).text()).contains("[REDACTED]").doesNotContain("a@b.com");
    }

    @Test
    void redactsStreamedTextEvents() {
        ModelRequest request = new ModelRequest(ModelRef.of(ProviderId.create(), ModelId.create()),
                List.of(), List.of(), List.of(), null, null, null, null, null);
        HookResult result = hook.afterModelCall(new HookContexts.AfterModelCall(
                SessionId.create(), AgentId.create(), request,
                List.of(new ModelEvent.TextDelta("b", "a@b.com"), new ModelEvent.Finished(
                        de.augmentia.oc.engine.core.model.FinishReason.NORMAL,
                        de.augmentia.oc.engine.core.model.TokenCount.zero(), null))));

        List<ModelEvent> events = ((HookResult.Replace<List<ModelEvent>>) result).value();
        assertThat(((ModelEvent.TextDelta) events.getFirst()).text()).isEqualTo("[REDACTED]");
    }
}
