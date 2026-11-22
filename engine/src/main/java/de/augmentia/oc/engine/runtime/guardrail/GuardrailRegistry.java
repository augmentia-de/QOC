package de.augmentia.oc.engine.runtime.guardrail;

import de.augmentia.oc.engine.core.contract.tool.Guardrail;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Registry that maps guardrail names to implementations.
 * Supports built-in guardrails and custom registrations.
 */
public final class GuardrailRegistry {

    private final Map<String, Guardrail> guardrails = new ConcurrentHashMap<>();

    public GuardrailRegistry() {
        // Register built-ins
        for (String name : BuiltInGuardrails.availableNames()) {
            Guardrail g = BuiltInGuardrails.byName(name);
            if (g != null) guardrails.put(name, g);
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