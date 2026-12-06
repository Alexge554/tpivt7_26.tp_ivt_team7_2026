package ru.ssau.autoreview.controller;

import java.util.Map;
import jakarta.persistence.EntityNotFoundException;
import jakarta.validation.ConstraintViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class ApiExceptionHandler {
    private static final org.slf4j.Logger logger = org.slf4j.LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(ru.ssau.autoreview.github.GithubException.class)
    ResponseEntity<?> github(ru.ssau.autoreview.github.GithubException exception) {
        return ResponseEntity.status(exception.status()).body(ApiErrors.body(
                exception.code(), exception.getMessage(), Map.of()));
    }

    @ExceptionHandler(ru.ssau.autoreview.service.AnalysisLaunchException.class)
    ResponseEntity<?> analysisLaunch(ru.ssau.autoreview.service.AnalysisLaunchException exception) {
        return ResponseEntity.status(exception.status()).body(ApiErrors.body(
                exception.code(), exception.getMessage(), exception.details()));
    }

    @ExceptionHandler(ru.ssau.autoreview.llm.fix.FixException.class)
    ResponseEntity<?> fix(ru.ssau.autoreview.llm.fix.FixException exception) {
        return ResponseEntity.status(exception.status()).body(ApiErrors.body(
                exception.code(), exception.getMessage(), Map.of()));
    }

    @ExceptionHandler(ru.ssau.autoreview.service.ProjectNameTakenException.class)
    ResponseEntity<?> projectNameTaken(ru.ssau.autoreview.service.ProjectNameTakenException exception) {
        return error(HttpStatus.CONFLICT, "conflict", exception.getMessage(),
                Map.of("fields", java.util.List.of(Map.of("path", "name", "code", "duplicate",
                        "message", exception.getMessage()))));
    }

    @ExceptionHandler(org.springframework.security.access.AccessDeniedException.class)
    void accessDenied(org.springframework.security.access.AccessDeniedException exception) {
        throw exception;
    }

    @ExceptionHandler(org.springframework.dao.DataIntegrityViolationException.class)
    ResponseEntity<?> conflict(Exception exception) {
        return error(HttpStatus.CONFLICT, "conflict", "Действие невозможно в текущем состоянии", Map.of());
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<?> other(Exception exception) {
        int status = exception instanceof org.springframework.web.ErrorResponse response
                ? response.getStatusCode().value() : 500;
        if (status >= 500) logger.error("Request processing failed: {}", exception.getClass().getSimpleName());
        return ResponseEntity.status(status).body(ApiErrors.body(ApiErrors.code(status),
                status >= 500 ? "Внутренняя ошибка сервера" : "Запрос не может быть выполнен", Map.of()));
    }
    @ExceptionHandler({EntityNotFoundException.class, NoResourceFoundException.class})
    ResponseEntity<?> notFound(Exception exception) {
        return error(HttpStatus.NOT_FOUND, "not_found", "Объект не найден", Map.of());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<?> malformedJson(Exception exception) {
        return error(HttpStatus.BAD_REQUEST, "bad_request", "Некорректное тело запроса", Map.of());
    }

    @ExceptionHandler(org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class)
    ResponseEntity<?> invalidType(org.springframework.web.method.annotation.MethodArgumentTypeMismatchException exception) {
        return error(HttpStatus.UNPROCESSABLE_ENTITY, "validation_error", "Поля запроса не прошли проверку.",
                Map.of("fields", java.util.List.of(Map.of("path", exception.getName(),
                        "code", "invalid_type", "message", "Некорректный формат поля"))));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<?> validation(MethodArgumentNotValidException exception) {
        var fields = exception.getBindingResult().getFieldErrors().stream()
                .map(field -> Map.of("path", snakeCase(field.getField()), "code", fieldCode(field.getCode()),
                        "message", field.getDefaultMessage() == null ? "Некорректное значение" : field.getDefaultMessage()))
                .toList();
        return error(HttpStatus.UNPROCESSABLE_ENTITY, "validation_error",
                "Поля запроса не прошли проверку.", Map.of("fields", fields));
    }

    @ExceptionHandler({IllegalArgumentException.class, ConstraintViolationException.class})
    ResponseEntity<?> invalidValue(Exception exception) {
        return error(HttpStatus.UNPROCESSABLE_ENTITY, "validation_error",
                "Поля запроса не прошли проверку.", Map.of());
    }

    static ResponseEntity<?> error(HttpStatus status, String code, String message, Map<String, Object> details) {
        return ResponseEntity.status(status).body(ApiErrors.body(code, message, details));
    }

    /** Пути полей в ошибках — как в JSON запроса: repoFullName → repo_full_name. */
    static String snakeCase(String field) {
        return field.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(java.util.Locale.ROOT);
    }

    private static String fieldCode(String code) {
        if (code == null) return "invalid_type";
        return switch (code) {
            case "NotNull", "NotBlank", "NotEmpty" -> "required";
            case "Min", "Max", "Positive", "PositiveOrZero", "Size", "DecimalMin", "DecimalMax" -> "out_of_range";
            default -> "invalid_type";
        };
    }
}
