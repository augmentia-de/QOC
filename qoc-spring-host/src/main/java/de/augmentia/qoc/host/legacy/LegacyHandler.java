package de.augmentia.qoc.host.legacy;

import java.lang.reflect.Method;
import java.util.Map;

/** A matched legacy JAX-RS resource method. */
public record LegacyHandler(Object bean, Method method, Map<String, String> pathVariables,
                            String produces) {

    public LegacyHandler {
        if (bean == null) throw new IllegalArgumentException("bean must not be null");
        if (method == null) throw new IllegalArgumentException("method must not be null");
        pathVariables = pathVariables == null ? Map.of() : Map.copyOf(pathVariables);
    }
}
