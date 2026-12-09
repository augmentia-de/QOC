package de.augmentia.oc.engine.adapter.langchain4j.supervisor;

import de.augmentia.oc.engine.core.port.runtime.Supervisor;

import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;

import java.util.Locale;

/**
 * Supervisor over a LangChain4j {@link ChatModel}.
 *
 * <p>One prompt per decision, strict answer format: an agent name or
 * {@code DONE}. Unknown or unparsable answers terminate the plan instead of
 * looping; the host still enforces its budget and fingerprint gates.</p>
 */
public final class LangChain4jSupervisor implements Supervisor {

    private static final String SYSTEM_PROMPT =
            "You are a supervisor. Choose the next agent or finish. "
            + "Answer with exactly one agent name from the list, or DONE. No explanation.";

    private final ChatModel chatModel;

    public LangChain4jSupervisor(ChatModel chatModel) {
        this.chatModel = chatModel;
    }

    @Override
    public Decision next(Plan plan, State state) {
        if (plan == null || state == null) throw new IllegalArgumentException("plan and state must not be null");
        if (plan.agents().isEmpty()) return Decision.done("no agents available");
        if (chatModel == null) return Decision.done("no supervisor model configured");
        String reply;
        try {
            ChatResponse response = chatModel.chat(ChatRequest.builder()
                    .messages(SystemMessage.from(SYSTEM_PROMPT), UserMessage.from(prompt(plan, state)))
                    .build());
            reply = response == null || response.aiMessage() == null || response.aiMessage().text() == null
                    ? "" : response.aiMessage().text().trim();
        } catch (RuntimeException e) {
            return Decision.done("supervisor failed: " + e.getMessage());
        }
        return parse(reply, plan);
    }

    static Decision parse(String reply, Plan plan) {
        String text = reply == null ? "" : reply.trim();
        String upper = text.toUpperCase(Locale.ROOT);
        if (upper.equals("DONE") || upper.startsWith("DONE") || text.isEmpty()) {
            return Decision.done(text.isEmpty() ? "supervisor finished" : text);
        }
        for (String agent : plan.agents()) {
            if (upper.equals(agent.toUpperCase(Locale.ROOT))
                    || upper.contains(agent.toUpperCase(Locale.ROOT))) {
                return Decision.delegate(agent, "Continue the goal: " + plan.goal());
            }
        }
        return Decision.done("supervisor chose an unknown agent: " + text);
    }

    static String prompt(Plan plan, State state) {
        StringBuilder builder = new StringBuilder();
        builder.append("Goal: ").append(plan.goal()).append('\n');
        builder.append("Available agents: ").append(String.join(", ", plan.agents())).append('\n');
        builder.append("Completed steps: ")
                .append(state.completedSteps().isEmpty() ? "none" : String.join(" -> ", state.completedSteps()))
                .append('\n');
        if (!state.lastOutput().isBlank()) {
            String last = state.lastOutput();
            if (last.length() > 2000) last = last.substring(0, 2000) + "…";
            builder.append("Last output: ").append(last).append('\n');
        }
        builder.append("Next agent (or DONE):");
        return builder.toString();
    }
}
