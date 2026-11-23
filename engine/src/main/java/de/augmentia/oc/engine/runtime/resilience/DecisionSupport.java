package de.augmentia.oc.engine.runtime.resilience;

import de.augmentia.oc.engine.core.port.runtime.DecisionModel;

/**
 * SPI for decision-model integration in the resilience layer.
 *
 * <p>The core engine discovers an optional implementation through
 * {@link java.util.ServiceLoader}. Without one (for example in the
 * {@code native-core} profile), triage and loop detection use their built-in
 * heuristics only.</p>
 */
public interface DecisionSupport {

    /** Whether this implementation should be used in the current build. */
    default boolean enabled() { return true; }

    /** Wraps the loop detector with decision-model confirmation (fail-open). */
    LoopDetector wrapLoop(LoopDetector delegate, DecisionModel decisionModel);

    /** Wraps the triage service with decision-model classification (fail-open). */
    TriageService wrapTriage(TriageService delegate, DecisionModel decisionModel);
}
