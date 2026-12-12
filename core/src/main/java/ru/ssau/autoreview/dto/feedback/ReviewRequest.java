package ru.ssau.autoreview.dto.feedback;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import ru.ssau.autoreview.entity.enums.ReviewStatus;

/** Тело {@code PUT /quality/feedback/{id}/review}: решение по отметке и ссылка на задачу. */
public record ReviewRequest(
        @NotNull(message = "Укажите решение") ReviewStatus status,
        @Size(max = 300, message = "Ссылка не длиннее 300 символов")
        @Pattern(regexp = "https://github\\.com/\\S+", message = "Ссылка на задачу или PR GitHub") String issue_url) {}
