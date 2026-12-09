package de.augmentia.qoc.runtime.spring;

import de.augmentia.oc.engine.core.model.DecisionRequest;
import de.augmentia.oc.engine.core.model.DecisionResult;
import de.augmentia.oc.engine.core.port.runtime.DecisionModel;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * QOC {@link DecisionModel} on a Spring AI {@link ChatModel}: the decision
 * question is sent as a prompt and the model's answer becomes the decision.
 */
public final class ChatModelDecisionModel implements DecisionModel {

    private final ChatModel chatModel;

    public ChatModelDecisionModel(ChatModel chatModel) {
        if (chatModel == null) throw new IllegalArgumentException("chatModel must not be null");
        this.chatModel = chatModel;
    }

    @Override
    public DecisionResult decide(DecisionRequest request) {
        if (request == null) throw new IllegalArgumentException("request must not be null");
        long started = System.nanoTime();
        ChatResponse response = chatModel.call(new Prompt(promptFor(request)));
        String answer = response == null || response.getResult() == null
                ? ""
                : response.getResult().getOutput().getText();
        if (answer == null) answer = "";
        answer = answer.trim();
        long latency = (System.nanoTime() - started) / 1_000_000L;
        return new DecisionResult(request.taskType(), answer,
                answer.isEmpty() ? List.of() : List.of(answer), List.of(), 0, false, latency);
    }

    @Override
    public boolean isAvailable() {
        return true;
    }

    /** Deterministic prompt: task, question(s), context and options. */
    static String promptFor(DecisionRequest request) {
        List<String> lines = new ArrayList<>();
        lines.add("Task: " + request.taskType());
        if (!request.question().isBlank()) {
            lines.add("Question: " + request.question());
        }
        for (String question : request.questions()) {
            lines.add("Question: " + question);
        }
        if (!request.context().isBlank()) {
            lines.add("Context:");
            lines.add(request.context());
        }
        if (!request.options().isEmpty()) {
            lines.add("Options:");
            for (Map.Entry<String, Object> option : request.options().entrySet()) {
                lines.add("- " + option.getKey() + ": " + option.getValue());
            }
        }
        lines.add("Answer with the decision only.");
        return String.join("\n", lines);
    }
}
