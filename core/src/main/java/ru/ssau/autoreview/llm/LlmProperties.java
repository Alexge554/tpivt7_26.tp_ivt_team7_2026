package ru.ssau.autoreview.llm;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Настройки LLM-провайдера (переменные окружения LLM_*). По умолчанию LLM выключена: анализ работает только
 * со статическими правилами, как в MVP.
 *
 * @param provider       none — LLM выключена, stub — заглушка с фиксированным ответом (тесты, CI), deepseek — DeepSeek API
 * @param model          модель провайдера, например deepseek-flash
 * @param apiKey         ключ API; хранится только в окружении
 * @param baseUrl        адрес API в формате OpenAI
 * @param requestTimeout таймаут одного запроса (NFR-02: 30 с)
 * @param maxRetries     число повторов после неудачной попытки (NFR-02, FR-23: 2)
 * @param retryBackoff   пауза перед первым повтором, дальше удваивается
 * @param maxOutputTokens предел длины ответа модели
 */
@ConfigurationProperties("autoreview.llm")
public record LlmProperties(
        @DefaultValue("none") String provider,
        @DefaultValue("deepseek-flash") String model,
        @DefaultValue("") String apiKey,
        @DefaultValue("https://api.deepseek.com") URI baseUrl,
        @DefaultValue("30s") Duration requestTimeout,
        @DefaultValue("2") int maxRetries,
        @DefaultValue("1s") Duration retryBackoff,
        @DefaultValue("1024") int maxOutputTokens) {

    public LlmProperties {
        provider = provider == null ? "none" : provider.trim().toLowerCase();
        if (!provider.equals("none") && !provider.equals("stub") && !provider.equals("deepseek")) {
            throw new IllegalArgumentException("LLM_PROVIDER: допустимы none, stub, deepseek");
        }
        if (model == null || model.isBlank()) throw new IllegalArgumentException("LLM_MODEL не задан");
        if (requestTimeout.isNegative() || requestTimeout.isZero() || retryBackoff.isNegative()) {
            throw new IllegalArgumentException("Таймауты LLM должны быть положительными");
        }
        if (maxRetries < 0 || maxRetries > 5) throw new IllegalArgumentException("LLM max-retries: от 0 до 5");
        if (maxOutputTokens < 16) throw new IllegalArgumentException("LLM max-output-tokens: не меньше 16");
        if (baseUrl.getHost() == null || baseUrl.getUserInfo() != null || baseUrl.getQuery() != null
                || baseUrl.getFragment() != null
                || !("https".equals(baseUrl.getScheme())
                || ("http".equals(baseUrl.getScheme()) && "127.0.0.1".equals(baseUrl.getHost())))) {
            throw new IllegalArgumentException("LLM API должен использовать HTTPS (HTTP разрешён только для 127.0.0.1 в тестах)");
        }
        apiKey = apiKey == null ? "" : apiKey.trim();
    }

    /** Без ключа в выводе: toString записей попадает в логи. */
    @Override
    public String toString() {
        return "LlmProperties[provider=" + provider + ", model=" + model + ", baseUrl=" + baseUrl
                + ", apiKey=" + (apiKey.isEmpty() ? "<empty>" : "<set>") + "]";
    }
}
