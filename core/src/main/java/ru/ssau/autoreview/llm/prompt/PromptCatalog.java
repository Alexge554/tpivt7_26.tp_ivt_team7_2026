package ru.ssau.autoreview.llm.prompt;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Промпты из ресурсов {@code prompts/}. Для правила и назначения берётся наибольшая версия файла. Общие
 * системные инструкции — {@code prompts/_common/system.v<N>.md}. Объяснение и исправление ({@code explain},
 * {@code fix}) подходят для любого правила: если у правила нет своего промпта, берётся
 * {@code prompts/_common/<purpose>.v<N>.md}.
 */
@Component
public class PromptCatalog {
    static final int MAX_VERSION = 50;
    private static final Pattern RULE = Pattern.compile("(?:[A-Z]{3,4}|A11Y)-\\d{3}");
    private static final Pattern PURPOSE = Pattern.compile("verify|llm_rule|explain|fix");
    private static final Pattern COMMON = Pattern.compile("explain|fix");

    private final ObjectMapper mapper;
    private final String root;
    private final Map<String, Optional<PromptTemplate>> templates = new ConcurrentHashMap<>();
    private volatile Versioned system;

    record Versioned(String text, int version) {}

    @Autowired
    public PromptCatalog(ObjectMapper mapper) {
        this(mapper, "prompts");
    }

    PromptCatalog(ObjectMapper mapper, String root) {
        this.mapper = mapper;
        this.root = root;
    }

    /** Промпт правила или пусто, если для правила и назначения промпта нет. */
    public Optional<PromptTemplate> find(String ruleId, String purpose) {
        if (!RULE.matcher(ruleId).matches() || !PURPOSE.matcher(purpose).matches()) {
            throw new IllegalArgumentException("Неверное правило или назначение промпта");
        }
        return templates.computeIfAbsent(ruleId + "/" + purpose, key -> load(ruleId, purpose));
    }

    public String system() {
        return systemVersioned().text();
    }

    public String systemVersionTag() {
        return "system.v" + systemVersioned().version();
    }

    private Versioned systemVersioned() {
        if (system == null) {
            system = latest(root + "/_common/system").orElseThrow(
                    () -> new IllegalStateException("Нет prompts/_common/system.v1.md"));
        }
        return system;
    }

    private Optional<PromptTemplate> load(String ruleId, String purpose) {
        var task = latest(root + "/" + ruleId + "/" + purpose);
        if (task.isEmpty() && COMMON.matcher(purpose).matches()) task = latest(root + "/_common/" + purpose);
        if (task.isEmpty()) return Optional.empty();
        // Схема правила (prompts/<RULE>/<purpose>.schema.v<N>.json) или общая для назначения (prompts/_schemas).
        var schemaText = latest(root + "/" + ruleId + "/" + purpose + ".schema", ".json")
                .or(() -> latest(root + "/_schemas/" + purpose, ".json"))
                .orElseThrow(() -> new IllegalStateException("Нет схемы ответа для " + purpose));
        JsonNode schema;
        try {
            schema = mapper.readTree(schemaText.text());
        } catch (IOException exception) {
            throw new IllegalStateException("Схема ответа " + purpose + " не является JSON", exception);
        }
        return Optional.of(new PromptTemplate(ruleId, purpose, task.get().version(), task.get().text().strip(),
                schema, schemaText.version()));
    }

    private Optional<Versioned> latest(String base) {
        return latest(base, ".md");
    }

    private Optional<Versioned> latest(String base, String extension) {
        Versioned found = null;
        for (int version = 1; version <= MAX_VERSION; version++) {
            String text = read(base + ".v" + version + extension);
            if (text != null) found = new Versioned(text, version);
        }
        return Optional.ofNullable(found);
    }

    private static String read(String path) {
        try (InputStream in = PromptCatalog.class.getClassLoader().getResourceAsStream(path)) {
            return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
