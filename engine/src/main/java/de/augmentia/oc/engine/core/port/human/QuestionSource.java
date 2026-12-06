package de.augmentia.oc.engine.core.port.human;

import de.augmentia.oc.engine.core.model.SessionId;

import java.util.List;

/** Human-in-the-loop question source (structured questions during a run). */
public interface QuestionSource {

    /**
     * Legacy blocking API. Async-capable sources should implement
     * {@link #open(SessionId, List)}, {@link #active(SessionId)} and
     * {@link #consumeAnswer(SessionId, String)} instead.
     */
    Answer ask(SessionId session, List<Question> questions);

    /**
     * Opens a question without waiting for the human. Returns a handle when
     * the source supports asynchronous HITL; the caller pauses the run and
     * resumes it after the answer is available.
     */
    default de.augmentia.oc.engine.core.model.Option<QuestionHandle> open(
            SessionId session, List<Question> questions) {
        return de.augmentia.oc.engine.core.model.Option.none();
    }

    /** Returns the currently pending question for the session, if any. */
    default de.augmentia.oc.engine.core.model.Option<QuestionHandle> active(SessionId session) {
        return de.augmentia.oc.engine.core.model.Option.none();
    }

    /** Consumes a ready answer, removing it from the pending state. */
    default de.augmentia.oc.engine.core.model.Option<Answer> consumeAnswer(
            SessionId session, String questionId) {
        return de.augmentia.oc.engine.core.model.Option.none();
    }

    record QuestionHandle(String id, String url) {
        public QuestionHandle {
            if (id == null || id.isBlank()) throw new IllegalArgumentException("id must not be blank");
            if (url == null) url = "";
        }
    }

    record Question(String header, String question, List<Option> options, boolean multiple) {
        public Question {
            if (header == null) header = "";
            if (question == null) question = "";
            options = options == null ? List.of() : List.copyOf(options);
        }
    }

    record Option(String label, String description) {
        public Option {
            if (label == null) label = "";
            if (description == null) description = "";
        }
    }

    record Answer(List<String> selected, String text) {
        public Answer {
            selected = selected == null ? List.of() : List.copyOf(selected);
            if (text == null) text = "";
        }
    }
}
