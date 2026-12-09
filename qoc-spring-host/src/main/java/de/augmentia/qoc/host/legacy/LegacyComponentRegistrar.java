package de.augmentia.qoc.host.legacy;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.RequestScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import jakarta.ws.rs.Path;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.support.BeanDefinitionBuilder;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.context.annotation.ImportBeanDefinitionRegistrar;
import org.springframework.core.type.AnnotationMetadata;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.util.ClassUtils;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

/**
 * Strangler Fig S1: registers the CDI components of the Quarkus host as Spring
 * beans, so the legacy {@code Engine} and its resources run under Spring while
 * the Quarkus host keeps running.
 *
 * <p>Scanned: {@code @ApplicationScoped}, {@code @RequestScoped},
 * {@code @Singleton} and {@code @Path} classes below the configured base
 * package. Request-scoped beans are registered as singletons for now (the
 * legacy state holders are request-local by construction); a later step can map
 * them to the Spring request scope.</p>
 */
public final class LegacyComponentRegistrar implements ImportBeanDefinitionRegistrar {

    @Override
    public void registerBeanDefinitions(AnnotationMetadata metadata, BeanDefinitionRegistry registry) {
        Object configured = metadata.getAnnotationAttributes(EnableLegacyBridge.class.getName()).get("basePackage");
        List<Class<?>> components = new ArrayList<>();
        for (String basePackage : String.valueOf(configured).split(",")) {
            if (!basePackage.isBlank()) components.addAll(scan(basePackage.trim()));
        }
        for (Class<?> type : components) {
            if (!isConcrete(type)) continue;
            String beanName = beanName(type.getName());
            if (registry.containsBeanDefinition(beanName)) continue;
            registry.registerBeanDefinition(beanName,
                    BeanDefinitionBuilder.rootBeanDefinition(LegacyFactoryBean.class)
                            .addConstructorArgValue(type)
                            .getBeanDefinition());
            registerProducers(type, beanName, registry);
        }
    }

    static List<Class<?>> scan(String basePackage) {
        ClassPathScanningCandidateComponentProvider scanner =
                new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(ApplicationScoped.class));
        scanner.addIncludeFilter(new AnnotationTypeFilter(RequestScoped.class));
        scanner.addIncludeFilter(new AnnotationTypeFilter(Singleton.class));
        scanner.addIncludeFilter(new AnnotationTypeFilter(Path.class));
        List<Class<?>> types = new ArrayList<>();
        for (BeanDefinition candidate : scanner.findCandidateComponents(basePackage)) {
            String name = candidate.getBeanClassName();
            try {
                types.add(ClassUtils.forName(name, LegacyComponentRegistrar.class.getClassLoader()));
            } catch (ClassNotFoundException | LinkageError ignored) {
                // A class that cannot load cannot be a bean; the Quarkus host keeps it.
            }
        }
        return types;
    }

    private static boolean isConcrete(Class<?> type) {
        return !type.isInterface() && !type.isEnum() && !type.isAnnotation()
                && !Modifier.isAbstract(type.getModifiers());
    }

    /** CDI bean name: simple name with a lower-case first character. */
    static String beanName(String className) {
        int dot = className.lastIndexOf('.');
        String simple = className.substring(dot + 1);
        return Character.toLowerCase(simple.charAt(0)) + simple.substring(1);
    }

    private static void registerProducers(Class<?> type, String beanName, BeanDefinitionRegistry registry) {
        for (Method method : type.getDeclaredMethods()) {
            if (!method.isAnnotationPresent(Produces.class)) continue;
            if (method.getReturnType() == void.class) continue;
            String producerName = beanName + "#" + method.getName();
            if (registry.containsBeanDefinition(producerName)) continue;
            registry.registerBeanDefinition(producerName,
                    BeanDefinitionBuilder.rootBeanDefinition(LegacyFactoryBean.class)
                            .addConstructorArgValue(type)
                            .addConstructorArgValue(method)
                            .getBeanDefinition());
        }
    }
}
