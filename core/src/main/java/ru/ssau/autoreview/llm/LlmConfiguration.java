package ru.ssau.autoreview.llm;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Выбор провайдера по LLM_PROVIDER. Отсутствие ключа не мешает запуску приложения: провайдер становится
 * недоступным, а анализ работает без LLM (FR-30).
 */
@Configuration
@EnableConfigurationProperties(LlmProperties.class)
public class LlmConfiguration {
    private static final Logger log = LoggerFactory.getLogger(LlmConfiguration.class);

    @Bean
    LlmProvider llmProvider(LlmProperties properties, ObjectMapper mapper) {
        return create(properties, mapper);
    }

    static LlmProvider create(LlmProperties properties, ObjectMapper mapper) {
        return switch (properties.provider()) {
            case "stub" -> new StubLlmProvider();
            case "deepseek" -> {
                if (properties.apiKey().isEmpty()) {
                    log.warn("LLM_PROVIDER=deepseek, но LLM_API_KEY не задан: проверки с LLM выключены");
                    yield new DisabledLlmProvider("deepseek", properties.model(), "Не задан ключ LLM_API_KEY");
                }
                yield new DeepSeekProvider(properties, mapper);
            }
            default -> new DisabledLlmProvider("none", properties.model(), "LLM выключена (LLM_PROVIDER=none)");
        };
    }
}
