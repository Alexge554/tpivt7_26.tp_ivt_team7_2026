package ru.ssau.autoreview.dto.project;

import java.util.List;
import com.fasterxml.jackson.annotation.JsonProperty;

/** Ответ {@code GET /projects} в общем формате постраничного вывода. */
public record ProjectList(
        List<ProjectItem> items,
        long total,
        int page,
        @JsonProperty("page_size") int pageSize) {
    public ProjectList {
        items = List.copyOf(items);
    }
}
