package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.oc.engine.adapter.StorageFactory;
import de.augmentia.oc.engine.adapter.fs.NioFileSystem;
import de.augmentia.oc.engine.adapter.memory.RuntimeState;
import de.augmentia.oc.engine.adapter.time.SystemClock;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.wiring.StorageConfig;
import de.augmentia.oc.engine.core.wiring.StorageKind;
import de.augmentia.oc.engine.core.wiring.Stores;
import de.augmentia.oc.engine.runtime.QocEngine;
import de.augmentia.qoc.workflowrunner.store.InMemoryWorkflowStore;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkflowExecutorResumeGuardTest {

    private static QocEngine engine() {
        StorageConfig config = new StorageConfig(StorageKind.MEMORY);
        RuntimeState memory = new RuntimeState();
        Stores stores = StorageFactory.create(config, memory, null, new SystemClock(),
                new NioFileSystem(Path.of(".")));
        return QocEngine.create(stores, config, new SystemClock(), false);
    }

    @Test
    void resumeRejectsARunThatAlreadyOwnsTheExecutionSlot() {
        QocEngine engine = engine();
        SessionId session = engine.createSession("workflow:test", "tester", "workspace");
        WorkflowRunControl control = new WorkflowRunControl();
        WorkflowExecutor executor = new WorkflowExecutor(engine, new InMemoryWorkflowStore(),
                null, null, 5, "start", null, control);

        control.tryActivate(session.value());

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> executor.resume(session.value(), "approve", null));
        assertTrue(error.getMessage().contains("still active"));

        // The failed attempt must not leak the slot.
        control.deactivate(session.value());
        assertTrue(control.tryActivate(session.value()));
    }

    @Test
    void resumeReleasesTheSlotWhenTheRunDoesNotExist() {
        QocEngine engine = engine();
        SessionId session = engine.createSession("workflow:test", "tester", "workspace");
        WorkflowRunControl control = new WorkflowRunControl();
        WorkflowExecutor executor = new WorkflowExecutor(engine, new InMemoryWorkflowStore(),
                null, null, 5, "start", null, control);

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> executor.resume(session.value(), "approve", null));
        assertTrue(error.getMessage().contains("not found"));

        assertTrue(control.tryActivate(session.value()));
    }
}
