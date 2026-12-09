package de.augmentia.oc.engine.core.noop;

import de.augmentia.oc.engine.core.contract.tool.ToolSearch;
import de.augmentia.oc.engine.core.contract.tool.ToolSearchQuery;
import de.augmentia.oc.engine.core.contract.tool.ToolSnapshot;
import de.augmentia.oc.engine.core.model.ToolName;

import java.util.Set;

/** Tool search disabled: discovers nothing, the snapshot stays unchanged. */
public final class NoOpToolSearch implements ToolSearch {

    public static final NoOpToolSearch INSTANCE = new NoOpToolSearch();

    private NoOpToolSearch() {
    }

    @Override
    public Set<ToolName> discover(ToolSearchQuery query, ToolSnapshot snapshot) {
        return Set.of();
    }
}
