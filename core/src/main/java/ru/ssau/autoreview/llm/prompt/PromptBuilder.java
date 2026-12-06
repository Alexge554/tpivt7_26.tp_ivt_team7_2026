package ru.ssau.autoreview.llm.prompt;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import ru.ssau.autoreview.llm.LlmRequest;

/**
 * Собирает запрос к модели по NFR-12: инструкции → описание правила → задача → контекст → код в разделителях
 * с пометкой «недоверенные данные» → JSON-схема ответа. Код и контекст маскируются (NFR-22) и укладываются
 * в бюджет токенов (NFR-13). Разделители содержат хэш фрагмента, поэтому код не может «закрыть» свой блок.
 */
@Component
public class PromptBuilder {
    /** NFR-13: контекст одного запроса не более 6000 токенов. */
    public static final int MAX_TOKENS = 6000;

    private final PromptCatalog catalog;
    private final ObjectMapper mapper;
    private final SecretMasker masker = new SecretMasker();
    private final CodeContext contexts = new CodeContext();
    private final int maxTokens;

    @Autowired
    public PromptBuilder(PromptCatalog catalog, ObjectMapper mapper) {
        this(catalog, mapper, MAX_TOKENS);
    }

    PromptBuilder(PromptCatalog catalog, ObjectMapper mapper, int maxTokens) {
        this.catalog = catalog;
        this.mapper = mapper;
        this.maxTokens = maxTokens;
    }

    /** Описание правила из каталога (rules.title, docs.what). */
    public record RuleInfo(String id, String title, String description) {}

    /**
     * Что проверить.
     *
     * @param file      путь файла в PR
     * @param source    исходник файла целиком
     * @param lineStart первая строка замечания (с 1)
     * @param lineEnd   последняя строка замечания
     * @param finding   сообщение анализатора; доверенный текст, его пишет наш код
     */
    public record Input(String file, String source, int lineStart, int lineEnd, String finding, String context) {
        public Input {
            Objects.requireNonNull(file);
            Objects.requireNonNull(source);
            if (lineStart < 1 || lineEnd < lineStart) throw new IllegalArgumentException("Неверные строки замечания");
        }

        public Input(String file, String source, int lineStart, int lineEnd, String finding) {
            this(file, source, lineStart, lineEnd, finding, null);
        }
    }

    /**
     * Готовый запрос.
     *
     * @param request       запрос к провайдеру
     * @param template      промпт и схема ответа
     * @param maskedSource  исходник после маскировки — с ним сверяются цитаты (FR-24)
     * @param fragment      фрагмент, отправленный модели
     * @param fragmentHash  SHA-256 отправленного кода и контекста — часть ключа кэша (FR-25)
     * @param maskedSecrets сколько значений замаскировано
     * @param tokens        оценка размера запроса в токенах
     */
    public record Prepared(LlmRequest request, PromptTemplate template, String maskedSource, CodeContext.Fragment fragment,
            String fragmentHash, int maskedSecrets, int tokens) {}

    public Prepared build(PromptTemplate template, RuleInfo rule, Input input) {
        var masked = masker.mask(input.source());
        String system = catalog.system();
        String schema = schemaText(template);
        String head = header(rule, template, input);
        String tail = "\n## Формат ответа\n\nОтветь одним JSON-объектом по этой схеме, без текста вокруг:\n\n" + schema + "\n";
        int reserved = CodeContext.tokens(system) + CodeContext.tokens(head) + CodeContext.tokens(tail) + 200;
        int budget = Math.max(200, maxTokens - reserved);
        var fragment = contexts.extract(masked.text(), input.lineStart(), input.lineEnd(), budget);

        // Дополнительный контекст (аннотации класса, middleware, глобальная настройка) — тоже код из PR.
        String extra = input.context() == null || input.context().isBlank() ? "" : masker.mask(input.context()).text().strip();
        int extraBudget = Math.max(0, budget - CodeContext.tokens(fragment.text()) - 50);
        if (CodeContext.tokens(extra) > extraBudget) extra = extra.substring(0, Math.min(extra.length(), extraBudget * 3));
        // Объяснение и исправление относятся к конкретным строкам: два замечания в одном методе не делят ответ кэша.
        String lines = "explain".equals(template.purpose()) || "fix".equals(template.purpose())
                ? "\n@" + input.lineStart() + "-" + input.lineEnd() : "";
        String hash = sha256(fragment.text() + "\n" + String.join("\n", fragment.signatures()) + "\n" + extra + lines);
        String nonce = hash.substring(0, 12);
        var user = new StringBuilder(head);
        if (!fragment.signatures().isEmpty() || !extra.isEmpty()) {
            user.append("\n## Контекст (недоверенные данные)\n\n");
            if (!extra.isEmpty()) user.append("Связанный код из того же файла:\n\n");
            else user.append("Сигнатуры других методов файла:\n\n");
            user.append("<<<UNTRUSTED_CONTEXT_").append(nonce).append(">>>\n");
            if (!extra.isEmpty()) user.append(extra).append(fragment.signatures().isEmpty() ? "" : "\n\n");
            user.append(String.join("\n", fragment.signatures()))
                    .append("\n<<<END_UNTRUSTED_CONTEXT_").append(nonce).append(">>>\n");
        }
        user.append("\n## Код (недоверенные данные)\n\n")
                .append("Файл: ").append(input.file()).append(", строки ").append(fragment.firstLine()).append("–")
                .append(fragment.lastLine()).append(". Замечание на строках ").append(input.lineStart()).append("–")
                .append(input.lineEnd()).append('.');
        if (fragment.truncated()) user.append(" Метод не поместился целиком, показаны строки вокруг замечания.");
        user.append("\n\n<<<UNTRUSTED_CODE_").append(nonce).append(">>>\n")
                .append(fragment.text())
                .append("\n<<<END_UNTRUSTED_CODE_").append(nonce).append(">>>\n")
                .append(tail);
        var request = new LlmRequest(system, user.toString());
        int tokens = CodeContext.tokens(system) + CodeContext.tokens(user.toString());
        return new Prepared(request, template, masked.text(), fragment, hash, masked.count(), tokens);
    }

    private static String header(RuleInfo rule, PromptTemplate template, Input input) {
        var head = new StringBuilder();
        head.append("## Правило ").append(rule.id()).append(". ").append(rule.title()).append("\n\n");
        if (rule.description() != null && !rule.description().isBlank()) head.append(rule.description().strip()).append("\n");
        head.append("\n## Задача\n\n").append(template.task()).append("\n");
        if (input.finding() != null && !input.finding().isBlank()) {
            head.append("\n## Замечание статического анализатора\n\n").append(input.finding().strip()).append("\n");
        }
        return head.toString();
    }

    private String schemaText(PromptTemplate template) {
        try {
            return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(template.schema());
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(exception);
        }
    }

    static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
