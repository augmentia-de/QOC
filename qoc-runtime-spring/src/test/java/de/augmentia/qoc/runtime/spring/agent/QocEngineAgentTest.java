package de.augmentia.qoc.runtime.spring.agent;

import de.augmentia.oc.engine.core.model.SessionId;
import org.junit.jupiter.api.Test;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.Feature;
import org.springframework.ai.agent.InteractionRequiredException;
import org.springframework.ai.agent.RunHook;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class QocEngineAgentTest {

    private final List<String> calls = new ArrayList<>();
    private final AtomicBoolean featureRan = new AtomicBoolean();

    private final QocEngineAgent.Runtime runtime = new QocEngineAgent.Runtime() {
        @Override
        public QocEngineAgent.Turn run(SessionId session, String input) {
            calls.add("run:" + input);
            if ("pause".equals(input)) {
                return new QocEngineAgent.Turn("", 0, 0,
                        new QocEngineAgent.Turn.Pause("approval-1", "http://approve", "confirm"));
            }
            return QocEngineAgent.Turn.completed("answer:" + input, 10, 4);
        }

        @Override
        public QocEngineAgent.Turn resume(SessionId session, String answer) {
            calls.add("resume:" + answer);
            return QocEngineAgent.Turn.completed("resumed:" + answer, 3, 2);
        }
    };

    @Test
    void runsTheQocTurnAndRecordsUsage() {
        QocEngineAgent agent = QocEngineAgent.builder(runtime).build();

        String output = agent.result("hello").output();

        assertThat(output).isEqualTo("answer:hello");
        assertThat(calls).containsExactly("run:hello");
    }

    @Test
    void aPauseBecomesAnInteractionRequired() {
        QocEngineAgent agent = QocEngineAgent.builder(runtime).build();

        assertThatThrownBy(() -> agent.result("pause"))
                .isInstanceOf(InteractionRequiredException.class)
                .satisfies(error -> assertThat(((InteractionRequiredException) error).getPayload())
                        .isEqualTo(new QocEngineAgent.Turn.Pause("approval-1", "http://approve", "confirm")));
    }

    @Test
    void featuresInstalledOnTheBuilderRunWithTheAgent() {
        Feature feature = pipeline -> pipeline.installHook(new RunHook() {
            @Override
            public void onRunStart(ExecutionContext context) {
                featureRan.set(true);
            }
        });
        QocEngineAgent agent = QocEngineAgent.builder(runtime).enable(feature).build();

        assertThat(agent.result("hello").output()).isEqualTo("answer:hello");
        assertThat(featureRan).isTrue();
    }
}
