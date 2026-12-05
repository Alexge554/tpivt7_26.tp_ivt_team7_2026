package ru.ssau.autoreview.llm;

/**
 * LLM выключена ({@code none}) или выбранный провайдер не настроен (нет ключа). Любой запрос завершается
 * {@link LlmException#NOT_CONFIGURED}, анализ продолжается только со статическими правилами.
 */
final class DisabledLlmProvider implements LlmProvider {
    private final String name;
    private final String model;
    private final String reason;

    DisabledLlmProvider(String name, String model, String reason) {
        this.name = name;
        this.model = model;
        this.reason = reason;
    }

    @Override public String name() { return name; }
    @Override public String model() { return model; }
    @Override public String kind() { return null; }
    @Override public boolean available() { return false; }

    @Override
    public LlmResponse complete(LlmRequest request) {
        throw LlmException.notConfigured(reason);
    }
}
