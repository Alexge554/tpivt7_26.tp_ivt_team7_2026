package ru.ssau.autoreview.llm;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import ru.ssau.autoreview.llm.prompt.AnswerValidator;
import ru.ssau.autoreview.llm.prompt.PromptBuilder;

/**
 * Запрос к модели с проверкой ответа: JSON-схема и цитаты. Ответ, не прошедший проверку, запрашивается повторно
 * до {@code maxRetries} раз (FR-23), затем {@link LlmException#INVALID_RESPONSE}. Ошибки доступа к провайдеру
 * пробрасываются как есть: их повторяет сам провайдер.
 */
@Component
public class LlmGateway {
    private static final Logger log = LoggerFactory.getLogger(LlmGateway.class);
    private final LlmProvider provider;
    private final int maxRetries;

    public LlmGateway(LlmProvider provider, @Value("${autoreview.llm.max-retries:2}") int maxRetries) {
        this.provider = provider;
        this.maxRetries = Math.max(0, maxRetries);
    }

    /**
     * Проверенный ответ.
     *
     * @param json     ответ модели, соответствующий схеме
     * @param response последний ответ провайдера (модель, токены)
     * @param requests сколько запросов к провайдеру понадобилось
     */
    public record Answer(JsonNode json, LlmResponse response, int requests) {}

    public boolean available() {
        return provider.available();
    }

    public Answer ask(PromptBuilder.Prepared prompt) {
        return ask(prompt, () -> {});
    }

    /**
     * @param beforeRequest вызывается перед каждым запросом к провайдеру; может выбросить {@link LlmException},
     *                      например при исчерпании бюджета
     */
    public Answer ask(PromptBuilder.Prepared prompt, Runnable beforeRequest) {
        List<String> errors = List.of();
        for (int attempt = 1; attempt <= maxRetries + 1; attempt++) {
            beforeRequest.run();
            LlmResponse response = provider.complete(prompt.request());
            errors = AnswerValidator.validate(response.json(), prompt);
            if (errors.isEmpty()) return new Answer(response.json(), response, attempt);
            log.warn("LLM answer for {} rejected (attempt {}): {} problem(s)", prompt.template().versionTag(), attempt, errors.size());
        }
        throw new LlmException(LlmException.INVALID_RESPONSE,
                "Ответ модели не прошёл проверку: " + String.join("; ", errors), false);
    }
}
