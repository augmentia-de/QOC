package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.model.HumanTask;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class EmailHitlChannelTest {

    @Test
    void renderContainsTaskContextAndLink() {
        EmailHitlChannel channel = new EmailHitlChannel();
        channel.baseUrl = "https://qoc.example";
        HumanTask task = new HumanTask("task-1", "run-1", "run-1", "wf", "review",
                "Review contract", "role:qa", HumanTask.Status.OPEN,
                Instant.parse("2026-01-01T00:00:00Z"),
                Instant.parse("2026-01-02T00:00:00Z"), "", "", "email", Instant.EPOCH);

        String text = channel.render(task);

        assertThat(text).contains("task-1", "Review contract", "wf", "run-1", "review",
                "role:qa", "2026-01-02T00:00:00Z", "https://qoc.example/workflow?run=run-1");
    }

    @Test
    void unconfiguredChannelIsNotEnabled() {
        assertThat(new EmailHitlChannel().isConfigured()).isFalse();
    }
}
