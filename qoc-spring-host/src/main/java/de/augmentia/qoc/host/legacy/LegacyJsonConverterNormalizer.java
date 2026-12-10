package de.augmentia.qoc.host.legacy;

import org.springframework.context.ApplicationListener;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter;

import java.util.ArrayList;
import java.util.List;

/**
 * Normalizes the MVC converter list after all configurers ran: one Jackson 2
 * converter with the legacy mapper first, no Jackson 3 JSON converter. The
 * legacy domain types need the Jackson 2 modules and custom deserializers.
 */
public final class LegacyJsonConverterNormalizer implements ApplicationListener<ContextRefreshedEvent> {

    private final com.fasterxml.jackson.databind.ObjectMapper legacyObjectMapper;

    public LegacyJsonConverterNormalizer(com.fasterxml.jackson.databind.ObjectMapper legacyObjectMapper) {
        this.legacyObjectMapper = legacyObjectMapper;
    }

    @Override
    public void onApplicationEvent(ContextRefreshedEvent event) {
        RequestMappingHandlerAdapter adapter = event.getApplicationContext()
                .getBeanProvider(RequestMappingHandlerAdapter.class)
                .getIfAvailable();
        if (adapter == null) return;
        List<HttpMessageConverter<?>> converters = new ArrayList<>(adapter.getMessageConverters());
        converters.removeIf(converter -> converter instanceof MappingJackson2HttpMessageConverter);
        converters.removeIf(converter -> converter.getClass().getSimpleName()
                .equals("JacksonJsonHttpMessageConverter"));
        converters.add(0, new MappingJackson2HttpMessageConverter(legacyObjectMapper));
        adapter.setMessageConverters(converters);
    }
}
