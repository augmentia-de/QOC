package de.augmentia.oc.engine.core.contract.tool;

import de.augmentia.oc.engine.core.model.ToolName;

import java.util.Set;

/**
 * Optional tool-discovery contract. A search implementation returns tool names
 * that become additionally visible for the <em>next</em> model request; the
 * permission-filtered snapshot stays frozen per request.
 *
 * <p>The contract belongs to the consumer ({@code ContextBuilder}), not to the
 * adapter. Implementations must only return tools contained in the given
 * snapshot; the consumer re-applies permission rules regardless.</p>
 */
public interface ToolSearch {

    /** Returns additionally visible tool names for the query, at most the query's limit. */
    Set<ToolName> discover(ToolSearchQuery query, ToolSnapshot snapshot);
}
