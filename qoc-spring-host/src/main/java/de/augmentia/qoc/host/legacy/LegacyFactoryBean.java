package de.augmentia.qoc.host.legacy;

import jakarta.annotation.PostConstruct;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.springframework.beans.factory.FactoryBean;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;
import org.springframework.core.env.Environment;
import org.springframework.util.ReflectionUtils;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Type;
import java.util.List;
import java.util.Optional;

/**
 * Strangler Fig S1: creates one legacy CDI component with manual CDI
 * semantics:
 *
 * <ul>
 *   <li>constructor injection from the Spring context,</li>
 *   <li>{@code @Inject} field injection, with {@code @ConfigProperty}
 *       resolved from the Spring {@code Environment} and {@code Instance<T>}
 *       as a context proxy,</li>
 *   <li>{@code @PostConstruct} invocation.</li>
 * </ul>
 *
 * <p>Registered as a {@link FactoryBean} on purpose: Spring does not run its
 * own autowiring on the product, so {@code @Inject @ConfigProperty} fields are
 * not mistaken for bean dependencies.</p>
 */
public final class LegacyFactoryBean implements FactoryBean<Object>, ApplicationContextAware {

    private final Class<?> type;
    private final java.lang.reflect.Method producer;
    private ApplicationContext context;
    private volatile Object instance;

    public LegacyFactoryBean(Class<?> type) {
        this(type, null);
    }

    /** @param producer a {@code @Produces} method of {@code type}, or {@code null} for the type itself */
    public LegacyFactoryBean(Class<?> type, java.lang.reflect.Method producer) {
        if (type == null) throw new IllegalArgumentException("type must not be null");
        this.type = type;
        this.producer = producer;
    }

    @Override
    public void setApplicationContext(ApplicationContext context) {
        this.context = context;
    }

    @Override
    public Object getObject() {
        Object created = this.instance;
        if (created == null) {
            synchronized (this) {
                created = this.instance;
                if (created == null) {
                    created = create();
                    this.instance = created;
                }
            }
        }
        return created;
    }

    @Override
    public Class<?> getObjectType() {
        return producer == null ? type : producer.getReturnType();
    }

    @Override
    public boolean isSingleton() {
        return true;
    }

    private Object create() {
        if (producer != null) {
            return invokeProducer();
        }
        Object bean = instantiate();
        injectFields(bean);
        invokePostConstruct(bean);
        return bean;
    }

    private Object invokeProducer() {
        Object declaringBean = this.context.getBean(type);
        Class<?>[] parameterTypes = producer.getParameterTypes();
        java.lang.annotation.Annotation[][] annotations = producer.getParameterAnnotations();
        Type[] genericTypes = producer.getGenericParameterTypes();
        Object[] arguments = new Object[parameterTypes.length];
        for (int i = 0; i < parameterTypes.length; i++) {
            ConfigProperty configProperty = annotation(annotations[i], ConfigProperty.class);
            if (configProperty != null) {
                arguments[i] = configValue(parameterTypes[i], configProperty.name(), configProperty.defaultValue());
            } else {
                arguments[i] = resolve(parameterTypes[i], genericTypes[i]);
            }
        }
        try {
            producer.setAccessible(true);
            return producer.invoke(declaringBean, arguments);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("cannot invoke producer " + producer, e);
        }
    }

    private static <A extends java.lang.annotation.Annotation> A annotation(
            java.lang.annotation.Annotation[] annotations, Class<A> type) {
        for (java.lang.annotation.Annotation annotation : annotations) {
            if (type.isInstance(annotation)) return type.cast(annotation);
        }
        return null;
    }

    private Object instantiate() {
        Constructor<?> constructor = chooseConstructor();
        try {
            constructor.setAccessible(true);
            Class<?>[] parameterTypes = constructor.getParameterTypes();
            Type[] genericTypes = constructor.getGenericParameterTypes();
            Object[] arguments = new Object[parameterTypes.length];
            for (int i = 0; i < parameterTypes.length; i++) {
                arguments[i] = resolve(parameterTypes[i], genericTypes[i]);
            }
            return constructor.newInstance(arguments);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("cannot instantiate legacy bean " + type.getName(), e);
        }
    }

    private Constructor<?> chooseConstructor() {
        Constructor<?>[] constructors = type.getDeclaredConstructors();
        for (Constructor<?> constructor : constructors) {
            if (constructor.getParameterCount() == 0) return constructor;
        }
        if (constructors.length == 1) return constructors[0];
        java.util.Arrays.sort(constructors,
                java.util.Comparator.comparingInt((Constructor<?> c) -> c.getParameterCount()).reversed());
        return constructors[0];
    }

    private void injectFields(Object bean) {
        for (Class<?> current = bean.getClass(); current != null && current != Object.class;
                current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                ConfigProperty configProperty = field.getAnnotation(ConfigProperty.class);
                Instance<?> instance = null;
                Object value;
                if (configProperty != null) {
                    value = configValue(field.getType(), configProperty.name(), configProperty.defaultValue());
                } else if (field.getAnnotation(Inject.class) != null) {
                    if (field.getType() == Instance.class) {
                        value = LegacyInstances.proxy(this.context,
                                LegacyInstances.typeArgument(field, field.getGenericType()));
                    } else {
                        value = resolve(field.getType(), field.getGenericType());
                    }
                } else {
                    continue;
                }
                if (value != null) {
                    ReflectionUtils.makeAccessible(field);
                    ReflectionUtils.setField(field, bean, value);
                }
            }
        }
    }

    private void invokePostConstruct(Object bean) {
        ReflectionUtils.doWithMethods(bean.getClass(),
                method -> {
                    ReflectionUtils.makeAccessible(method);
                    ReflectionUtils.invokeMethod(method, bean);
                },
                method -> method.isAnnotationPresent(PostConstruct.class) && method.getParameterCount() == 0);
    }

    private Object resolve(Class<?> requiredType, Type genericType) {
        if (requiredType == Instance.class) {
            return LegacyInstances.proxy(this.context, LegacyInstances.typeArgument(null, genericType));
        }
        try {
            return this.context.getBean(requiredType);
        } catch (org.springframework.beans.BeansException e) {
            if (requiredType.isPrimitive()) {
                return primitiveDefault(requiredType);
            }
            throw new IllegalStateException("cannot resolve legacy dependency "
                    + requiredType.getName() + " for " + type.getName(), e);
        }
    }

    private Object configValue(Class<?> fieldType, String name, String defaultValue) {
        Environment environment = this.context.getEnvironment();
        String key = name == null || name.isBlank()
                ? type.getName() + ".config" : name;
        String raw = environment.getProperty(key);
        // @ConfigProperty's default value is a sentinel when none is declared.
        if (raw == null && defaultValue != null && !defaultValue.isEmpty()
                && !ConfigProperty.UNCONFIGURED_VALUE.equals(defaultValue)) {
            raw = defaultValue;
        }
        if (fieldType == Optional.class) {
            return Optional.ofNullable(raw);
        }
        if (raw == null) {
            return null;
        }
        if (fieldType == List.class) {
            return java.util.Arrays.stream(raw.split(",")).map(String::trim)
                    .filter(part -> !part.isEmpty()).toList();
        }
        if (fieldType == java.time.Duration.class) {
            return java.time.Duration.parse(raw.trim());
        }
        if (this.context.getEnvironment() instanceof org.springframework.core.env.ConfigurableEnvironment configurable
                && configurable.getConversionService() != null) {
            return configurable.getConversionService().convert(raw, fieldType);
        }
        return raw;
    }

    private static Object primitiveDefault(Class<?> type) {
        if (type == boolean.class) return false;
        if (type == char.class) return '\0';
        if (type == byte.class) return (byte) 0;
        if (type == short.class) return (short) 0;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        if (type == float.class) return 0f;
        if (type == double.class) return 0d;
        return null;
    }
}
