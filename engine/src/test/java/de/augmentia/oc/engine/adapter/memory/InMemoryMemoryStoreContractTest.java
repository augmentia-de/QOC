package de.augmentia.oc.engine.adapter.memory;

import de.augmentia.oc.engine.contract.MemoryStoreContract;
import de.augmentia.oc.engine.core.port.store.MemoryStore;

class InMemoryMemoryStoreContractTest extends MemoryStoreContract {

    private final MemoryStore store = new InMemoryMemoryStore();

    @Override
    protected MemoryStore store() {
        return store;
    }

    @Override
    protected void reset() {
        // A fresh store is created for every JUnit test instance.
    }
}
