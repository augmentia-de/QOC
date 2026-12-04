package de.augmentia.oc.engine.runtime.hitl;

import de.augmentia.oc.engine.core.model.HumanTask;
import de.augmentia.oc.engine.core.port.human.HitlChannel;

import java.util.logging.Logger;

/** Minimal channel that records HITL lifecycle events in the application log. */
public final class LoggingHitlChannel implements HitlChannel {

    private static final Logger LOG = Logger.getLogger(LoggingHitlChannel.class.getName());

    @Override
    public String name() {
        return "logging";
    }

    @Override
    public void taskOpened(HumanTask task) {
        LOG.info("HITL task opened: " + task.id() + " run=" + task.runId()
                + " node=" + task.nodeId() + " assignee=" + task.assignee());
    }

    @Override
    public void taskDecided(HumanTask task) {
        LOG.info("HITL task decided: " + task.id() + " decision=" + task.decision());
    }

    @Override
    public void taskExpired(HumanTask task) {
        LOG.info("HITL task expired: " + task.id());
    }
}
