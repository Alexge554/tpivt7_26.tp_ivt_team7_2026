package ru.ssau.autoreview.dto.feedback;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import ru.ssau.autoreview.entity.enums.FeedbackType;

/** Тело {@code POST /findings/{id}/feedback}: тип отметки и необязательный комментарий. */
public record FeedbackRequest(
        @NotNull(message = "Укажите тип отметки") FeedbackType type,
        @Size(max = 500, message = "Комментарий не длиннее 500 символов") String comment) {}
