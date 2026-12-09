package de.augmentia.qoc.runtime.spring;

import org.springframework.ai.chat.model.ChatModel;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring wiring for the QOC runtime adapters on Spring AI.
 */
@Configuration(proxyBeanMethods = false)
public class SpringProviderConfiguration {

    @Bean
    public SpringChatModelProvider springChatModelProvider(ChatModel chatModel) {
        return new SpringChatModelProvider(chatModel);
    }
}
