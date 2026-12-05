package ru.ssau.autoreview.llm;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import ru.ssau.autoreview.entity.enums.LlmPurpose;
import ru.ssau.autoreview.llm.prompt.PromptBuilder;
import ru.ssau.autoreview.llm.prompt.PromptCatalog;

/**
 * Обращения к модели в рамках одного анализа: кэш (FR-25), бюджет запросов (NFR-14), учёт для метаданных
 * анализа (NFR-10, NFR-11). Не потокобезопасна: один анализ выполняется одним воркером.
 *
 * <p>Если провайдер выключен, не принял ключ, исчерпал баланс или недоступен после повторов, остальные запросы
 * этого анализа сразу завершаются той же ошибкой, чтобы не ждать таймаут на каждом замечании. Ответ из кэша
 * при этом по-прежнему выдаётся.
 */
public final class LlmSession {
    private static final Set<String> STICKY = Set.of(LlmException.NOT_CONFIGURED, LlmException.AUTH,
            LlmException.BALANCE, LlmException.UNAVAILABLE);

    private final LlmProvider provider;
    private final LlmGateway gateway;
    private final LlmCacheService cache;
    private final PromptCatalog catalog;
    private final int budget;
    private int requests;
    private int cacheHits;
    private Boolean available;
    private LlmException failure;
    private final Set<String> models = new TreeSet<>();
    private final Set<String> prompts = new TreeSet<>();

    LlmSession(LlmProvider provider, LlmGateway gateway, LlmCacheService cache, PromptCatalog catalog, int budget) {
        this.provider = provider;
        this.gateway = gateway;
        this.cache = cache;
        this.catalog = catalog;
        this.budget = Math.max(0, budget);
    }

    /** Проверенный ответ модели. */
    public record Result(JsonNode json, boolean cached) {}

    /**
     * Итог для analyses: llm_available, llm_requests, llm_cache_hits, llm_provider_kind и versions.llm.
     *
     * @param available null — к модели не обращались
     */
    public record Stats(Boolean available, int requests, int cacheHits, String providerKind, Map<String, Object> versions) {}

    /**
     * Ответ из кэша или от модели.
     *
     * @throws LlmException недоступность провайдера, исчерпанный бюджет или ответ, не прошедший проверку
     */
    public Result ask(PromptBuilder.Prepared prompt, LlmPurpose purpose) {
        var template = prompt.template();
        var key = new LlmCacheService.Key(prompt.fragmentHash(), template.ruleId(), purpose, template.promptVersion(),
                catalog.systemVersionTag(), provider.model());
        var cached = cache.find(key);
        if (cached.isPresent()) {
            cacheHits++;
            prompts.add(template.versionTag());
            return new Result(cached.get(), true);
        }
        if (failure != null) throw new LlmException(failure.code(), failure.getMessage(), false);
        LlmGateway.Answer answer;
        try {
            answer = gateway.ask(prompt, () -> {
                if (requests >= budget) {
                    throw new LlmException(LlmException.BUDGET_EXHAUSTED,
                            "Исчерпан бюджет запросов к LLM на анализ (" + budget + ")", false);
                }
                requests++;
            });
        } catch (LlmException exception) {
            if (STICKY.contains(exception.code())) {
                failure = exception;
                available = false;
            }
            throw exception;
        }
        if (available == null) available = true;
        models.add(answer.response().model());
        prompts.add(template.versionTag());
        cache.store(key, answer.json());
        return new Result(answer.json(), false);
    }

    public boolean budgetLeft() {
        return requests < budget;
    }

    public Stats stats() {
        var versions = new LinkedHashMap<String, Object>();
        versions.put("provider", provider.name());
        versions.put("model", provider.model());
        if (!models.isEmpty()) versions.put("models", models.stream().toList());
        versions.put("system_prompt", catalog.systemVersionTag());
        if (!prompts.isEmpty()) versions.put("prompts", prompts.stream().toList());
        versions.put("budget", budget);
        if (failure != null) versions.put("error", failure.code());
        return new Stats(available, requests, cacheHits, provider.kind(), versions);
    }
}
