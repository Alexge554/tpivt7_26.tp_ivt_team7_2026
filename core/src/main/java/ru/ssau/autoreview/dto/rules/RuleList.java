package ru.ssau.autoreview.dto.rules;

import java.util.List;
import io.swagger.v3.oas.annotations.media.Schema;

public record RuleList(
        @Schema(description = "Все правила каталога, без пагинации, по id по возрастанию") List<RuleItem> items,
        @Schema(description = "Общее число правил", example = "24") int total) {
    public RuleList(List<RuleItem> items) {
        this(List.copyOf(items), items.size());
    }
}
