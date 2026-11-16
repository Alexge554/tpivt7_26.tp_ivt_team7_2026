package ru.ssau.autoreview.dto.github;

import java.util.List;
import com.fasterxml.jackson.annotation.JsonProperty;

/** Ответ {@code GET /github/repositories}; {@code install_url} — ссылка «Подключить ещё». */
public record RepositoryList(
        List<RepositoryItem> items,
        @JsonProperty("install_url") String installUrl) {
    public RepositoryList {
        items = List.copyOf(items);
    }
}
