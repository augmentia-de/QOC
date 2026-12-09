package de.augmentia.oc.engine.adapter.langchain4j.guardrails;

import de.augmentia.oc.engine.adapter.langchain4j.support.InvocationContexts;
import de.augmentia.oc.engine.core.contract.hook.EngineHook;
import de.augmentia.oc.engine.core.contract.hook.HookContexts;
import de.augmentia.oc.engine.core.contract.hook.HookResult;
import de.augmentia.oc.engine.core.contract.provider.ModelContent;
import de.augmentia.oc.engine.core.contract.provider.ModelEvent;
import de.augmentia.oc.engine.core.contract.provider.ModelMessage;
import de.augmentia.oc.engine.core.contract.provider.ModelRequest;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.guardrail.ChatExecutor;
import dev.langchain4j.guardrail.GuardrailRequestParams;
import dev.langchain4j.guardrail.GuardrailResult;
import dev.langchain4j.guardrail.InputGuardrail;
import dev.langchain4j.guardrail.InputGuardrailRequest;
import dev.langchain4j.guardrail.InputGuardrailResult;
import dev.langchain4j.guardrail.OutputGuardrail;
import dev.langchain4j.guardrail.OutputGuardrailRequest;
import dev.langchain4j.guardrail.OutputGuardrailResult;
import dev.langchain4j.model.chat.response.ChatResponse;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Bridges LangChain4j input/output guardrails into QOC's model-call hooks.
 *
 * <p>Input guardrails run before the model call; their rewritten text replaces
 * the text blocks of the last user message. Output guardrails run after the
 * model call; a rewritten response replaces the streamed text events, a
 * failure rejects the turn. Retry/reprompt cannot be honoured inside a hook
 * (it would start a second, unbudgeted model call), so those results are
 * rejected with an explicit reason instead.</p>
 *
 * <p>Tool input/output guardrails do not exist in LangChain4j 1.19.3; the QOC
 * tool guardrail path stays authoritative and unchanged.</p>
 */
public final class LangChain4jModelGuardrails implements EngineHook {

    private final List<InputGuardrail> inputGuardrails;
    private final List<OutputGuardrail> outputGuardrails;

    public LangChain4jModelGuardrails(List<InputGuardrail> inputGuardrails,
                                      List<OutputGuardrail> outputGuardrails) {
        this.inputGuardrails = inputGuardrails == null ? List.of() : List.copyOf(inputGuardrails);
        this.outputGuardrails = outputGuardrails == null ? List.of() : List.copyOf(outputGuardrails);
    }

    public static LangChain4jModelGuardrails empty() {
        return new LangChain4jModelGuardrails(List.of(), List.of());
    }

    public boolean isEmpty() {
        return inputGuardrails.isEmpty() && outputGuardrails.isEmpty();
    }

    @Override
    public String name() {
        return "langchain4j-model-guardrails";
    }

    @Override
    public int order() {
        return 100;
    }

    @Override
    public HookResult beforeModelCall(HookContexts.BeforeModelCall context) {
        if (inputGuardrails.isEmpty()) return HookResult.continueResult();
        InputGuardrailRequest request = InputGuardrailRequest.builder()
                .userMessage(lastUserMessage(context.request()))
                .commonParams(commonParams(context.sessionId() == null ? "qoc" : context.sessionId().value()))
                .build();
        boolean rewritten = false;
        for (InputGuardrail guardrail : inputGuardrails) {
            InputGuardrailResult result = guardrail.validate(request);
            if (!result.isSuccess()) {
                return new HookResult.Reject(reason("input", result));
            }
            if (result.hasRewrittenResult()) {
                request = request.withText(result.successfulText());
                rewritten = true;
            }
        }
        if (!rewritten) return HookResult.continueResult();
        return new HookResult.Replace(rewriteLastUserMessage(context.request(), request.userMessage()));
    }

    @Override
    public HookResult afterModelCall(HookContexts.AfterModelCall context) {
        if (outputGuardrails.isEmpty()) return HookResult.continueResult();
        String text = textOf(context.events());
        OutputGuardrailRequest request = OutputGuardrailRequest.builder()
                .responseFromLLM(ChatResponse.builder().aiMessage(AiMessage.from(text)).build())
                .chatExecutor(noChatExecutor())
                .requestParams(commonParams(context.sessionId() == null ? "qoc" : context.sessionId().value()))
                .build();
        boolean rewritten = false;
        for (OutputGuardrail guardrail : outputGuardrails) {
            OutputGuardrailResult result = guardrail.validate(request);
            if (!result.isSuccess()) {
                return new HookResult.Reject(reason("output", result));
            }
            if (result.hasRewrittenResult()) {
                request = request.withText(result.successfulText());
                rewritten = true;
            }
        }
        if (!rewritten) return HookResult.continueResult();
        return new HookResult.Replace(rewriteTextEvents(context.events(),
                request.responseFromLLM().aiMessage().text()));
    }

    private static GuardrailRequestParams commonParams(String sessionId) {
        return GuardrailRequestParams.builder()
                .userMessageTemplate("")
                .variables(java.util.Map.of())
                .invocationContext(InvocationContexts.minimal(
                        "de.augmentia.oc.engine.core.contract.hook.EngineHook", "guardrail",
                        List.of(sessionId)))
                .build();
    }

    /** Guardrails must not start an unbudgeted second model call from inside a hook. */
    private static ChatExecutor noChatExecutor() {
        return new ChatExecutor() {
            @Override
            public ChatResponse execute() {
                throw new IllegalStateException("retry/reprompt guardrails are not supported inside a QOC hook");
            }

            @Override
            public ChatResponse execute(List<ChatMessage> messages) {
                throw new IllegalStateException("retry/reprompt guardrails are not supported inside a QOC hook");
            }
        };
    }

    private static String reason(String stage, GuardrailResult<?> result) {
        String failures = result.failures().stream()
                .map(GuardrailResult.Failure::message)
                .collect(Collectors.joining("; "));
        String state = result.isFatal() ? "fatal" : "failed";
        return stage + " guardrail " + state + (failures.isBlank() ? "" : ": " + failures);
    }

    private static UserMessage lastUserMessage(ModelRequest request) {
        StringBuilder text = new StringBuilder();
        for (ModelMessage message : request.messages()) {
            if (message instanceof ModelMessage.User user) {
                text.setLength(0);
                for (ModelContent content : user.content()) {
                    if (content instanceof ModelContent.Text t) {
                        if (text.length() > 0) text.append('\n');
                        text.append(t.text());
                    }
                }
            }
        }
        return UserMessage.from(text.toString());
    }

    private static ModelRequest rewriteLastUserMessage(ModelRequest request, UserMessage rewritten) {
        List<ModelMessage> messages = new ArrayList<>(request.messages());
        int index = -1;
        for (int i = 0; i < messages.size(); i++) {
            if (messages.get(i) instanceof ModelMessage.User) index = i;
        }
        if (index < 0) return request;
        ModelMessage.User user = (ModelMessage.User) messages.get(index);
        List<ModelContent> content = new ArrayList<>();
        boolean textPlaced = false;
        for (ModelContent item : user.content()) {
            if (item instanceof ModelContent.Text) {
                if (!textPlaced) {
                    content.add(new ModelContent.Text(rewritten.singleText()));
                    textPlaced = true;
                }
            } else {
                content.add(item);
            }
        }
        if (!textPlaced) content.add(new ModelContent.Text(rewritten.singleText()));
        messages.set(index, new ModelMessage.User(content));
        return new ModelRequest(request.model(), request.system(), messages, request.tools(),
                request.toolChoice(), request.generation(), request.providerOptions(),
                request.headers(), request.cacheKey());
    }

    private static String textOf(List<ModelEvent> events) {
        StringBuilder text = new StringBuilder();
        for (ModelEvent event : events) {
            if (event instanceof ModelEvent.TextDelta delta) text.append(delta.text());
        }
        return text.toString();
    }

    /**
     * Replaces all text events with one rewritten block, keeping reasoning,
     * tool and finish events in their original order.
     */
    static List<ModelEvent> rewriteTextEvents(List<ModelEvent> events, String text) {
        List<ModelEvent> rewritten = new ArrayList<>();
        boolean inserted = false;
        for (ModelEvent event : events) {
            if (event instanceof ModelEvent.TextStarted
                    || event instanceof ModelEvent.TextDelta
                    || event instanceof ModelEvent.TextEnded) {
                if (!inserted) {
                    rewritten.add(new ModelEvent.TextStarted("block-1"));
                    rewritten.add(new ModelEvent.TextDelta("block-1", text));
                    rewritten.add(new ModelEvent.TextEnded("block-1", text));
                    inserted = true;
                }
                continue;
            }
            rewritten.add(event);
        }
        if (!inserted) {
            int finishIndex = rewritten.size();
            for (int i = 0; i < rewritten.size(); i++) {
                if (rewritten.get(i) instanceof ModelEvent.Finished) {
                    finishIndex = i;
                    break;
                }
            }
            rewritten.add(finishIndex, new ModelEvent.TextStarted("block-1"));
            rewritten.add(finishIndex + 1, new ModelEvent.TextDelta("block-1", text));
            rewritten.add(finishIndex + 2, new ModelEvent.TextEnded("block-1", text));
        }
        return List.copyOf(rewritten);
    }
}
