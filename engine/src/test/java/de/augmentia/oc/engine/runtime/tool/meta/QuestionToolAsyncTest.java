package de.augmentia.oc.engine.runtime.tool.meta;

import de.augmentia.oc.engine.core.contract.tool.ToolContext;
import de.augmentia.oc.engine.core.contract.tool.ToolOutcome;
import de.augmentia.oc.engine.core.error.PausedException;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.CallId;
import de.augmentia.oc.engine.core.model.MessageId;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.port.human.QuestionSource;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

class QuestionToolAsyncTest {

    @Test
    void asyncSourcePausesAndConsumesTheAnswerOnResume() {
        MutableSource source = new MutableSource();
        QuestionTool tool = new QuestionTool(source);
        ToolContext context = new ToolContext(SessionId.create(), AgentId.create(),
                MessageId.create(), CallId.create());

        PausedException paused = assertThrows(PausedException.class,
                () -> tool.executeWithRetry(input(), context));
        assertEquals("q-1", paused.approvalId());

        source.answer = new QuestionSource.Answer(List.of("yes"), "confirmed");
        ToolOutcome outcome = tool.executeWithRetry(input(), context);

        assertInstanceOf(ToolOutcome.Ok.class, outcome);
        assertEquals(1, source.consumeCalls);
    }

    private static JsonValue input() {
        JsonValue question = new JsonValue.Obj(Map.of(
                "header", new JsonValue.Str("Gate"),
                "question", new JsonValue.Str("Continue?")));
        return new JsonValue.Obj(Map.of("questions", new JsonValue.Arr(List.of(question))));
    }

    private static final class MutableSource implements QuestionSource {
        private QuestionSource.Answer answer;
        private int consumeCalls;
        private boolean opened;

        @Override
        public Answer ask(SessionId session, List<Question> questions) {
            if (answer == null) throw new AssertionError("async path must not block");
            return answer;
        }

        @Override
        public de.augmentia.oc.engine.core.model.Option<QuestionHandle> open(SessionId session, List<Question> questions) {
            opened = true;
            return de.augmentia.oc.engine.core.model.Option.some(new QuestionHandle("q-1", ""));
        }

        @Override
        public de.augmentia.oc.engine.core.model.Option<QuestionHandle> active(SessionId session) {
            return opened ? de.augmentia.oc.engine.core.model.Option.some(new QuestionHandle("q-1", "")) : de.augmentia.oc.engine.core.model.Option.none();
        }

        @Override
        public de.augmentia.oc.engine.core.model.Option<Answer> consumeAnswer(SessionId session, String questionId) {
            if (answer == null) return de.augmentia.oc.engine.core.model.Option.none();
            consumeCalls++;
            Answer result = answer;
            answer = null;
            return de.augmentia.oc.engine.core.model.Option.some(result);
        }
    }
}
