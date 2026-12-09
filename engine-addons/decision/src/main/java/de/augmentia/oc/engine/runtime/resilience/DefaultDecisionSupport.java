package de.augmentia.oc.engine.runtime.resilience;

import de.augmentia.oc.engine.core.port.runtime.DecisionModel;

/** Default decision support: consults the configured model, fail-open. */
public final class DefaultDecisionSupport implements DecisionSupport {

    @Override
    public LoopDetector wrapLoop(LoopDetector delegate, DecisionModel decisionModel) {
        return new DecisionLoopDetector(delegate, decisionModel);
    }

    @Override
    public TriageService wrapTriage(TriageService delegate, DecisionModel decisionModel) {
        return new DecisionTriageService(delegate, decisionModel);
    }
}
