package de.augmentia.oc.engine.adapter;

import de.augmentia.oc.engine.adapter.fs.NioFileSystem;
import de.augmentia.oc.engine.adapter.memory.RuntimeState;
import de.augmentia.oc.engine.adapter.time.SystemClock;
import de.augmentia.oc.engine.core.wiring.StorageConfig;
import de.augmentia.oc.engine.core.wiring.StorageKind;
import de.augmentia.oc.engine.core.wiring.Stores;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class StorageFactoryTest {

    @TempDir
    Path temp;

    @Test
    void memoryConfigurationCreatesAllPorts() {
        Stores stores = StorageFactory.create(new StorageConfig(StorageKind.MEMORY),
                new RuntimeState(), null, new SystemClock(), new NioFileSystem(temp));

        assertThat(stores.sessions()).isNotNull();
        assertThat(stores.conversation()).isNotNull();
        assertThat(stores.journal()).isNotNull();
        assertThat(stores.claims()).isNotNull();
        assertThat(stores.approvals()).isNotNull();
        assertThat(stores.credentials()).isNotNull();
        assertThat(stores.snapshots()).isNotNull();
        assertThat(stores.toolOutputs()).isNotNull();
        assertThat(stores.toolCache()).isNotNull();
    }

    @Test
    void toolFactoryCreatesDefaultDependencies() {
        var dependencies = ToolFactory.create(null);
        assertThat(dependencies.fileSystem()).isNotNull();
        assertThat(dependencies.processRunner()).isNotNull();
        assertThat(dependencies.httpTransport()).isNotNull();
    }
}
