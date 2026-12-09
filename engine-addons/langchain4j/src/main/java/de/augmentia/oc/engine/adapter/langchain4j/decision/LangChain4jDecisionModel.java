package de.augmentia.oc.engine.adapter.langchain4j.decision;

import de.augmentia.oc.engine.core.model.DecisionRequest;
import de.augmentia.oc.engine.core.model.DecisionResult;
import de.augmentia.oc.engine.core.port.runtime.DecisionModel;

import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * QOC {@link DecisionModel} over a LangChain4j {@link ChatModel}.
 *
 * <p>The pinned LangChain4j version (1.19.3) has no dedicated decision model,
 * so the decision task is expressed as a strict single-token prompt and the
 * reply is parsed back into the QOC result. Same three decision types as the
 * TypeSafe adapter: yes/no (default), choice ({@code options}) and scale
 * ({@code levels}). Fail-open: any error or unparsable reply yields an empty
 * answer with {@code noul=true}, so consumers keep their default behaviour.</p>
 */
public final class LangChain4jDecisionModel implements DecisionModel {

    private static final int MAX_INPUT_CHARS = 2000;
    private static final int MAX_QUESTIONS = 4;
    private static final String SYSTEM_PROMPT =
            "You are a decision component. Answer only with the requested token. "
            + "No explanation, no punctuation, no extra words.";

    private final ChatModel chatModel;

    public LangChain4jDecisionModel(ChatModel chatModel) {
        this.chatModel = chatModel;
    }

    @Override
    public boolean isAvailable() {
        return chatModel != null;
    }

    @Override
    public DecisionResult decide(DecisionRequest request) {
        if (request == null) throw new IllegalArgumentException("request must not be null");
        long start = System.currentTimeMillis();
        if (chatModel == null) return unavailable(request, start);
        String type = resolveType(request.taskType(), request.options());
        List<String> questions = effectiveQuestions(request);
        List<String> answers = new ArrayList<>();
        List<Double> probabilities = new ArrayList<>();
        boolean unknown = false;
        try {
            for (String question : questions) {
                String reply = ask(prompt(request, question, type));
                String answer = parse(type, reply, request.options());
                if (answer == null) {
                    unknown = true;
                    probabilities.add(0.0);
                    continue;
                }
                answers.add(answer);
                probabilities.add(0.5);
            }
        } catch (RuntimeException e) {
            return unavailable(request, start);
        }
        String first = answers.isEmpty() ? "" : answers.getFirst();
        return new DecisionResult(request.taskType(), first, List.copyOf(answers),
                List.copyOf(probabilities), answers.isEmpty() ? 0.0 : 0.5,
                answers.isEmpty() || unknown, System.currentTimeMillis() - start);
    }

    private String ask(String prompt) {
        ChatResponse response = chatModel.chat(ChatRequest.builder()
                .messages(SystemMessage.from(SYSTEM_PROMPT), UserMessage.from(prompt))
                .build());
        return response == null || response.aiMessage() == null || response.aiMessage().text() == null
                ? "" : response.aiMessage().text();
    }

    static String resolveType(String taskType, Map<String, Object> options) {
        if (options != null && options.get("type") instanceof String type) {
            return type.toLowerCase(Locale.ROOT);
        }
        if (taskType == null) return "yesno";
        String lower = taskType.toLowerCase(Locale.ROOT);
        if (lower.contains("choice") || lower.contains("classify")) return "choice";
        if (lower.contains("scale") || lower.contains("score")) return "scale";
        return "yesno";
    }

    static String prompt(DecisionRequest request, String question, String type) {
        StringBuilder builder = new StringBuilder();
        builder.append("Decision type: ").append(type).append('\n');
        builder.append("Question: ").append(question == null ? "" : question).append('\n');
        String context = request.context() == null ? "" : request.context();
        if (context.length() > MAX_INPUT_CHARS) {
            context = context.substring(0, MAX_INPUT_CHARS) + "…";
        }
        if (!context.isBlank()) builder.append("Context: ").append(context).append('\n');
        switch (type) {
            case "choice" -> builder.append("Answer with exactly one of these keys: ")
                    .append(String.join(", ", choiceOptions(request.options()).keySet())).append('\n');
            case "scale" -> builder.append("Answer with one level, preferably its number (1-")
                    .append(Math.max(2, scaleLevels(request.options()).size()))
                    .append("): ").append(String.join(", ", scaleLevels(request.options()))).append('\n');
            default -> builder.append("Answer with YES or NO.").append('\n');
        }
        builder.append("Answer:");
        return builder.toString();
    }

    /** Returns the canonical answer, or {@code null} when the reply is unusable. */
    static String parse(String type, String reply, Map<String, Object> options) {
        String text = reply == null ? "" : reply.trim();
        if (text.isEmpty()) return null;
        String lower = text.toLowerCase(Locale.ROOT);
        switch (type) {
            case "choice" -> {
                for (String key : choiceOptions(options).keySet()) {
                    if (lower.equals(key.toLowerCase(Locale.ROOT)) || lower.contains(key.toLowerCase(Locale.ROOT))) {
                        return key;
                    }
                }
                return null;
            }
            case "scale" -> {
                List<String> levels = scaleLevels(options);
                java.util.regex.Matcher number = java.util.regex.Pattern.compile("\\d+").matcher(text);
                if (number.find()) {
                    int index = Integer.parseInt(number.group()) - 1;
                    if (index >= 0 && index < levels.size()) return levels.get(index);
                    return null;
                }
                for (String level : levels) {
                    if (lower.equals(level.toLowerCase(Locale.ROOT))) return level;
                }
                return null;
            }
            default -> {
                boolean yes = lower.contains("yes") || lower.contains("true");
                boolean no = lower.contains("no") || lower.contains("false");
                if (yes && !no) return "yes";
                if (no && !yes) return "no";
                return null;
            }
        }
    }

    private static List<String> effectiveQuestions(DecisionRequest request) {
        List<String> questions = request.questions().isEmpty()
                ? List.of(request.question() == null ? "" : request.question())
                : request.questions();
        return questions.size() > MAX_QUESTIONS ? questions.subList(0, MAX_QUESTIONS) : questions;
    }

    private static Map<String, Object> choiceOptions(Map<String, Object> options) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (options != null && options.get("options") instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getKey() != null) {
                    result.put(String.valueOf(entry.getKey()),
                            entry.getValue() == null ? "" : String.valueOf(entry.getValue()));
                }
            }
        }
        if (result.isEmpty()) result.put("yes", "yes");
        return result;
    }

    private static List<String> scaleLevels(Map<String, Object> options) {
        List<String> levels = new ArrayList<>();
        if (options != null && options.get("levels") instanceof List<?> list) {
            for (Object level : list) if (level != null) levels.add(String.valueOf(level));
        }
        if (levels.isEmpty()) levels.addAll(List.of("low", "high"));
        if (levels.size() == 1) levels.add("high");
        return levels;
    }

    private static DecisionResult unavailable(DecisionRequest request, long start) {
        return new DecisionResult(request.taskType(), "", List.of(), List.of(), 0.0, true,
                System.currentTimeMillis() - start);
    }
}
