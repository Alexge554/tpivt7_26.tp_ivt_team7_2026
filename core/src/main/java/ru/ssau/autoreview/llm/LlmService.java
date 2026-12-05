package ru.ssau.autoreview.llm;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import ru.ssau.autoreview.llm.prompt.PromptCatalog;

/** Точка входа LLM-слоя для конвейера анализа: открывает сессию с бюджетом LLM_MAX_REQUESTS на один анализ. */
@Service
public class LlmService {
    private final LlmProvider provider;
    private final LlmGateway gateway;
    private final LlmCacheService cache;
    private final PromptCatalog catalog;
    private final int maxRequests;

    public LlmService(LlmProvider provider, LlmGateway gateway, LlmCacheService cache, PromptCatalog catalog,
            @Value("${autoreview.llm.max-requests:200}") int maxRequests) {
        if (maxRequests < 0) throw new IllegalArgumentException("LLM_MAX_REQUESTS не может быть отрицательным");
        this.provider = provider;
        this.gateway = gateway;
        this.cache = cache;
        this.catalog = catalog;
        this.maxRequests = maxRequests;
    }

    public boolean available() {
        return provider.available();
    }

    /** cloud или local; null, если LLM выключена. */
    public String providerKind() {
        return provider.available() ? provider.kind() : null;
    }

    /** Описание для GET /api/v1/config: доступность, тип провайдера, модель, нужно ли согласие. */
    public java.util.Map<String, Object> describe() {
        var result = new java.util.LinkedHashMap<String, Object>();
        result.put("enabled", provider.available());
        if (provider.available()) {
            result.put("provider", provider.name());
            result.put("kind", provider.kind());
            result.put("model", provider.model());
            result.put("consent_required", "cloud".equals(provider.kind()));
        }
        return result;
    }

    public LlmSession open() {
        return new LlmSession(provider, gateway, cache, catalog, maxRequests);
    }
}
