package de.augmentia.oc.engine.runtime.guardrail;

import de.augmentia.oc.engine.core.contract.tool.Guardrail;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Registry that maps guardrail names to implementations.
 * Guardrail families are contributed via {@link GuardrailContributor} and
 * discovered with {@link ServiceLoader}; engine-addon-guardrails supplies the
 * standard built-ins.
 */
public final class GuardrailRegistry {

    private static final Logger LOG = Logger.getLogger(GuardrailRegistry.class.getName());

    private final Map<String, Guardrail> guardrails = new ConcurrentHashMap<>();

    public GuardrailRegistry() {
        for (GuardrailContributor contributor
                : de.augmentia.oc.engine.core.wiring.AddonLoader.load(GuardrailContributor.class)) {
            if (contributor == null || !contributor.enabled()) continue;
            try {
                contributor.register(this);
            } catch (RuntimeException e) {
                LOG.log(Level.WARNING, "guardrail contributor failed: " + contributor.getClass().getName(), e);
            }
        }
    }

    public void register(Guardrail guardrail) {
        if (guardrail != null && guardrail.name() != null) {
            guardrails.put(guardrail.name(), guardrail);
        }
    }

    public Guardrail get(String name) {
        return name == null ? null : guardrails.get(name.trim().toLowerCase());
    }

    public List<Guardrail> resolve(List<String> names) {
        List<Guardrail> result = new ArrayList<>();
        if (names == null) return result;
        for (String name : names) {
            Guardrail g = get(name);
            if (g != null) result.add(g);
        }
        return result;
    }

    public List<String> available() {
        return new ArrayList<>(guardrails.keySet());
    }
}