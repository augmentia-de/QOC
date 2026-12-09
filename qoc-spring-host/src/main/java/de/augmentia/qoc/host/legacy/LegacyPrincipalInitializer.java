package de.augmentia.qoc.host.legacy;

import de.augmentia.qoc.host.security.SecuritySettings;
import org.springframework.beans.factory.config.BeanPostProcessor;

/**
 * Gives the legacy {@code PrincipalContext} the local admin in local mode, the
 * same default the Quarkus no-auth profile has. In an authenticated mode the
 * security integration sets the principal per request instead.
 */
public final class LegacyPrincipalInitializer implements BeanPostProcessor {

    private final SecuritySettings settings;

    public LegacyPrincipalInitializer(SecuritySettings settings) {
        this.settings = settings;
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        if (bean instanceof de.augmentia.oc.engine.http.security.PrincipalContext principalContext
                && (settings == null || !settings.authenticationRequired())
                && "anonymous".equals(principalContext.get().id())) {
            principalContext.set(de.augmentia.oc.engine.http.security.Principal.localAdmin());
        }
        return bean;
    }
}
