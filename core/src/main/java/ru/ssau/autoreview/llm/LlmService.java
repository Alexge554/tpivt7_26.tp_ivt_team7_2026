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

    public LlmSession open() {
        return new LlmSession(provider, gateway, cache, catalog, maxRequests);
    }
}
