package ru.ssau.autoreview.dto.project;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Тело {@code POST /projects}. Название обрезается по краям в сервисе, до проверки длины в БД. */
public record CreateProjectRequest(
        @Schema(description = "Название проекта, 1–100 символов, уникально у пользователя без учёта регистра",
                example = "shop-backend")
        @NotBlank(message = "Введите название проекта")
        @Size(max = 100, message = "Название — не больше 100 символов")
        String name,

        @Schema(description = "Репозиторий GitHub из GET /github/repositories", example = "acme/shop-backend")
        @JsonProperty("repo_full_name")
        @NotBlank(message = "Выберите репозиторий")
        @Size(max = 200, message = "Некорректное имя репозитория")
        @Pattern(regexp = "^[A-Za-z0-9-]+/[A-Za-z0-9._-]+$", message = "Некорректное имя репозитория")
        String repoFullName) {}
