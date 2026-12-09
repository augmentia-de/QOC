package de.augmentia.qoc.persistence.spring;

import de.augmentia.oc.engine.core.model.SessionEvent;
import org.junit.jupiter.api.Test;
import org.springframework.ai.session.EventType;

import java.util.LinkedHashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class QocEventTypesTest {

    @Test
    void mapsCamelCaseToStableSnakeCase() {
        assertThat(QocEventTypes.of("ExecutionStarted").name()).isEqualTo("QOC.EXECUTION_STARTED");
        assertThat(QocEventTypes.of("InboxDelivered").name()).isEqualTo("QOC.INBOX_DELIVERED");
        assertThat(QocEventTypes.of("WorkflowNodeCompleted").name()).isEqualTo("QOC.WORKFLOW_NODE_COMPLETED");
        assertThat(QocEventTypes.of("PromptRelationClassified").name()).isEqualTo("QOC.PROMPT_RELATION_CLASSIFIED");
    }

    @Test
    void everySessionEventVariantMapsToAUniqueValidType() {
        Set<String> names = new LinkedHashSet<>();
        for (Class<?> variant : SessionEvent.class.getPermittedSubclasses()) {
            EventType type = QocEventTypes.of(variant.getSimpleName());
            assertThat(type.name()).startsWith(QocEventTypes.PREFIX);
            assertThat(type.name().length()).isLessThanOrEqualTo(EventType.MAX_NAME_LENGTH);
            assertThat(names.add(type.name()))
                    .as("duplicate mapping for " + variant.getSimpleName())
                    .isTrue();
        }
        assertThat(names).hasSize(SessionEvent.class.getPermittedSubclasses().length);
    }

    @Test
    void rejectsBlankNames() {
        assertThatThrownBy(() -> QocEventTypes.of(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> QocEventTypes.of(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void recognisesTheQocNamespace() {
        assertThat(QocEventTypes.isQoc(QocEventTypes.of("ExecutionStarted"))).isTrue();
        assertThat(QocEventTypes.isQoc(EventType.MESSAGE)).isFalse();
    }
}
