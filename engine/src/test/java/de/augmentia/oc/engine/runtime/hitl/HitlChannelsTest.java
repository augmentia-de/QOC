package de.augmentia.oc.engine.runtime.hitl;

import de.augmentia.oc.engine.core.model.HumanTask;
import de.augmentia.oc.engine.core.port.human.HitlChannel;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class HitlChannelsTest {

    @Test
    void fansOutLifecycleEventsAndIsolatesFailures() {
        List<String> events = new ArrayList<>();
        HitlChannel good = new HitlChannel() {
            @Override public String name() { return "good"; }
            @Override public void taskOpened(HumanTask task) { events.add("opened"); }
            @Override public void taskDecided(HumanTask task) { events.add("decided"); }
            @Override public void taskExpired(HumanTask task) { events.add("expired"); }
        };
        HitlChannel broken = new HitlChannel() {
            @Override public String name() { return "broken"; }
            @Override public void taskOpened(HumanTask task) { throw new IllegalStateException("down"); }
        };
        HitlChannels channels = new HitlChannels(List.of(good, broken));
        HumanTask task = new HumanTask("task", "run", "run", "wf", "node", "title", "human",
                HumanTask.Status.OPEN, Instant.EPOCH, Instant.EPOCH, "", "", "api", Instant.EPOCH);

        channels.taskOpened(task);
        channels.taskDecided(task);
        channels.taskExpired(task);

        assertThat(events).containsExactly("opened", "decided", "expired");
        assertThat(channels.channels()).hasSize(2);
    }
}
