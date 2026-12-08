package de.augmentia.oc.engine.core.wiring;

import java.util.ArrayList;
import java.util.List;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.logging.Logger;

/**
 * Single discovery path for ServiceLoader-based engine addons.
 *
 * <p>The engine deliberately keeps optional addons out of the core classpath.
 * They are loaded through this helper so every addon family shares the same
 * classloader fallback and the same failure policy: a broken optional addon
 * must never prevent the engine from starting.</p>
 */
public final class AddonLoader {

    private static final Logger LOG = Logger.getLogger(AddonLoader.class.getName());

    private AddonLoader() {
    }

    public static <T> List<T> load(Class<T> type) {
        if (type == null) return List.of();
        List<T> addons = new ArrayList<>();
        try {
            ClassLoader loader = Thread.currentThread().getContextClassLoader();
            if (loader == null) loader = type.getClassLoader();
            for (T addon : ServiceLoader.load(type, loader)) {
                if (addon != null) addons.add(addon);
            }
        } catch (ServiceConfigurationError | RuntimeException e) {
            LOG.warning("addon discovery failed for " + type.getName() + ": " + e.getMessage());
        }
        return List.copyOf(addons);
    }
}
