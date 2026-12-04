package de.augmentia.oc.engine.runtime.hitl;

import de.augmentia.oc.engine.core.model.HumanTask;
import de.augmentia.oc.engine.core.port.human.HitlChannel;

import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Fan-out for HITL notifications. Each channel is isolated; a broken channel
 * is logged and skipped so the workflow and the other channels keep working.
 */
public final class HitlChannels {

    private static final Logger LOG = Logger.getLogger(HitlChannels.class.getName());

    private final List<HitlChannel> channels;

    public HitlChannels(List<HitlChannel> channels) {
        this.channels = channels == null ? List.of() : channels.stream()
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    public static HitlChannels empty() {
        return new HitlChannels(List.of());
    }

    public List<HitlChannel> channels() {
        return channels;
    }

    public void taskOpened(HumanTask task) {
        notifyChannels("opened", task, channel -> channel.taskOpened(task));
    }

    public void taskDecided(HumanTask task) {
        notifyChannels("decided", task, channel -> channel.taskDecided(task));
    }

    public void taskExpired(HumanTask task) {
        notifyChannels("expired", task, channel -> channel.taskExpired(task));
    }

    private void notifyChannels(String event, HumanTask task,
                                java.util.function.Consumer<HitlChannel> action) {
        if (task == null) return;
        for (HitlChannel channel : channels) {
            try {
                action.accept(channel);
            } catch (RuntimeException e) {
                LOG.log(Level.WARNING, "HITL channel '" + channel.name()
                        + "' failed for " + event + " task " + task.id(), e);
            }
        }
    }
}
