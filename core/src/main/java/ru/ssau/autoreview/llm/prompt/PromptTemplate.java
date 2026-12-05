package ru.ssau.autoreview.llm.prompt;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Objects;

/**
 * Версионированный промпт из {@code prompts/<RULE>/<purpose>.v<N>.md} (NFR-11) и схема ответа
 * {@code prompts/_schemas/<purpose>.v<M>.json}.
 *
 * @param ruleId  правило, например SEC-002
 * @param purpose verify, llm_rule, explain, fix (как llm_cache.purpose)
 * @param version номер версии N из имени файла
 * @param task    текст задачи для модели
 * @param schema  JSON-схема ответа
 * @param schemaVersion версия схемы
 */
public record PromptTemplate(String ruleId, String purpose, int version, String task, JsonNode schema, int schemaVersion) {
    public PromptTemplate {
        Objects.requireNonNull(ruleId);
        Objects.requireNonNull(purpose);
        Objects.requireNonNull(task);
        Objects.requireNonNull(schema);
    }

    /** Короткая версия для llm_cache.prompt_version (до 20 символов): v1.s1. */
    public String promptVersion() {
        return "v" + version + ".s" + schemaVersion;
    }

    /** Метка версии для метаданных анализа: SEC-002/verify.v1+schema.v1. */
    public String versionTag() {
        return ruleId + "/" + purpose + ".v" + version + "+schema.v" + schemaVersion;
    }
}
