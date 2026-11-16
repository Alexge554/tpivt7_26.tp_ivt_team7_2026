package ru.ssau.autoreview.dto.rules;

import java.util.List;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import ru.ssau.autoreview.entity.enums.CheckType;
import ru.ssau.autoreview.entity.enums.Platform;
import ru.ssau.autoreview.entity.enums.RuleCategory;
import ru.ssau.autoreview.entity.enums.Severity;

public record RuleItem(
        @Schema(example = "SEC-001") String id,
        @Schema(example = "Секреты в коде и токены в браузерном хранилище") String title,
        RuleCategory category,
        @JsonProperty("check_type")
        @Schema(type = "string", allowableValues = {"static", "llm"}) CheckType checkType,
        List<Platform> platforms,
        @JsonProperty("default_severity") Severity defaultSeverity,
        @JsonProperty("enabled_by_default")
        @Schema(description = "Настройка включения по умолчанию; не означает доступность запуска")
        boolean enabledByDefault,
        @Schema(description = "Фактическая готовность к запуску. Пока алгоритмы отсутствуют, false для всех правил, включая SEC-003 и REL-002")
        boolean available) {}
