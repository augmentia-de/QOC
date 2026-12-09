package de.augmentia.qoc.host.legacy;

import jakarta.enterprise.inject.Instance;
import org.springframework.context.ApplicationContext;
import org.springframework.core.ResolvableType;

import java.lang.reflect.Proxy;

/** CDI {@link Instance} proxies over a Spring {@link ApplicationContext}. */
final class LegacyInstances {

    private LegacyInstances() {
    }

    @SuppressWarnings("unchecked")
    static Instance<Object> proxy(ApplicationContext context, Class<?> target) {
        return (Instance<Object>) Proxy.newProxyInstance(Instance.class.getClassLoader(),
                new Class<?>[]{Instance.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "get" -> context.getBean(target);
                    case "isUnsatisfied" -> context.getBeanProvider(target).getIfAvailable() == null;
                    case "isResolvable" -> context.getBeanProvider(target).getIfAvailable() != null;
                    case "isAmbiguous" -> context.getBeansOfType(target).size() > 1;
                    case "iterator" -> context.getBeansOfType(target).values().iterator();
                    case "select" -> args != null && args.length > 0 && args[0] instanceof Class<?> subtype
                            ? proxy(context, subtype) : proxy(context, target);
                    case "handles" -> java.util.List.of();
                    case "destroy", "close" -> null;
                    case "toString" -> "Instance<" + target.getName() + ">";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> throw new UnsupportedOperationException(
                            "Instance method not bridged: " + method.getName());
                });
    }

    /** The raw type argument of an {@code Instance<T>} field or parameter. */
    static Class<?> typeArgument(java.lang.reflect.AnnotatedElement element, java.lang.reflect.Type generic) {
        ResolvableType type = ResolvableType.forType(generic);
        Class<?> resolved = type.getGeneric(0).toClass();
        return resolved != null ? resolved : Object.class;
    }
}
