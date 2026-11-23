package de.augmentia.oc.engine.core.wiring;


/**
 * Optional tool family contributed to the engine before its tool snapshot is
 * frozen.
 *
 * <p>Core only knows this SPI. Concrete contributors live in runtime or addon
 * modules and are discovered through {@link java.util.ServiceLoader} or passed
 * explicitly to {@link de.augmentia.oc.engine.runtime.QocEngine}.</p>
 */
public interface ToolContributor {

    /**
     * Registers zero or more tool definitions through the supplied sink.
     *
     * @param context immutable inputs needed to build the tools
     * @param registrar callback that forwards definitions to the engine registry
     */
    void register(ToolContributorContext context,
                  java.util.function.Consumer<de.augmentia.oc.engine.core.contract.tool.ToolDefinition> sink);
}
