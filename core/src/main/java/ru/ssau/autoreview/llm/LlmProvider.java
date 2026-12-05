package ru.ssau.autoreview.llm;

import java.util.LinkedHashMap;
import java.util.Map;

/** Единый интерфейс LLM-провайдера (FR-26). Реализации: DeepSeek, заглушка, выключенная LLM; позже Ollama (FR-27). */
public interface LlmProvider {
    /** none, stub, deepseek. */
    String name();

    /** Модель из настроек. Фактическая версия приходит в {@link LlmResponse#model()}. */
    String model();

    /** cloud или local — для analyses.llm_provider_kind; null, если LLM выключена. */
    String kind();

    /** Провайдер настроен и может принимать запросы. Сеть здесь не проверяется. */
    boolean available();

    /**
     * Запрос к модели с ответом в виде JSON-объекта.
     *
     * @throws LlmException при недоступности, отказе или невалидном ответе после всех повторов
     */
    LlmResponse complete(LlmRequest request);

    /** Состояние для /health. Ключ и адрес не раскрываются. */
    default Map<String, Object> status() {
        var status = new LinkedHashMap<String, Object>();
        status.put("provider", name());
        status.put("status", available() ? "configured" : "none".equals(name()) ? "disabled" : "not_configured");
        if (available()) status.put("model", model());
        return status;
    }
}
