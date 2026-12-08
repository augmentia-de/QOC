package de.augmentia.qoc.team.quarkus;

import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.qoc.team.api.TeamCreation;
import de.augmentia.qoc.team.port.AgentDirectory;
import de.augmentia.qoc.team.store.TeamStore;

import io.quarkus.runtime.StartupEvent;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/**
 * Startup reconciler for the provisioning journal.
 *
 * <p>Runs after {@code DatabaseMigration} (priority 50) and before workflow
 * recovery. A creation left in {@code pending} either has its team row (then
 * it is marked applied) or is marked failed; an agent compensation already ran
 * in the provisioner when the write failed.</p>
 */
@ApplicationScoped
public class TeamReconciler {

    private static final Logger LOG = Logger.getLogger(TeamReconciler.class);

    @Inject
    TeamStore store;

    @Inject
    AgentDirectory agents;

    @ConfigProperty(name = "qoc.team.enabled", defaultValue = "false")
    boolean enabled;

    void onStart(@Observes @Priority(200) StartupEvent event) {
        if (!enabled) return;
        reconcile();
    }

    /** Idempotent; also callable from tests and the doctor endpoint. */
    public int reconcile() {
        int repaired = 0;
        for (TeamCreation creation : store.pendingCreations()) {
            try {
                boolean teamExists = store.find(creation.teamId()).isPresent();
                if (!teamExists && creation.result() != null) {
                    for (var agent : creation.result().createdAgentIds()) {
                        try {
                            agents.remove(agent, Principal.system());
                        } catch (RuntimeException e) {
                            LOG.warnf("Team creation %s: agent %s could not be removed: %s",
                                    creation.id().value(), agent.value(), e.getMessage());
                        }
                    }
                }
                store.inTransaction(tx -> {
                    tx.markCreation(creation.id(), teamExists ? "applied" : "failed");
                    return null;
                });
                repaired++;
                LOG.infof("Team creation %s reconciled as %s", creation.id().value(),
                        teamExists ? "applied" : "failed");
            } catch (RuntimeException e) {
                LOG.warnf("Team creation %s could not be reconciled: %s",
                        creation.id().value(), e.getMessage());
            }
        }
        return repaired;
    }
}
