package ru.ssau.autoreview.llm;

/**
 * Сбой обращения к LLM. Сообщение не содержит промпт, ответ модели и ключ. По коду вызывающий решает,
 * как деградировать (FR-30): замечание получает verified=false, LLM-правило пропускается.
 */
public class LlmException extends RuntimeException {
    /** LLM выключена или не настроена (нет ключа). */
    public static final String NOT_CONFIGURED = "llm_not_configured";
    /** Сеть, таймаут, 5xx, 429 — после всех повторов. */
    public static final String UNAVAILABLE = "llm_unavailable";
    /** Ключ не принят (401, 403). */
    public static final String AUTH = "llm_auth_failed";
    /** Закончился баланс (402). */
    public static final String BALANCE = "llm_insufficient_balance";
    /** Запрос отклонён (400, 404, 422): ошибка в нашем запросе или модели. */
    public static final String REJECTED = "llm_request_rejected";
    /** Исчерпан бюджет запросов на анализ (NFR-14). */
    public static final String BUDGET_EXHAUSTED = "llm_budget_exhausted";
    /** Пустой, обрезанный или невалидный JSON после всех повторов (FR-23). */
    public static final String INVALID_RESPONSE = "llm_invalid_response";

    private final String code;
    private final boolean retryable;

    public LlmException(String code, String message, boolean retryable) {
        super(message);
        this.code = code;
        this.retryable = retryable;
    }

    public String code() { return code; }

    public boolean retryable() { return retryable; }

    static LlmException notConfigured(String message) { return new LlmException(NOT_CONFIGURED, message, false); }

    static LlmException unavailable(String message) { return new LlmException(UNAVAILABLE, message, true); }

    static LlmException invalid(String message) { return new LlmException(INVALID_RESPONSE, message, true); }
}
