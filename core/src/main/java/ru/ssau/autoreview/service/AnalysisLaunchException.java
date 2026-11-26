package ru.ssau.autoreview.service;

import java.util.List;
import java.util.Map;

/** Ошибка запуска анализа с HTTP-статусом и кодом из контракта API. */
public class AnalysisLaunchException extends RuntimeException {
    private final int status;
    private final String code;
    private final Map<String, Object> details;

    public AnalysisLaunchException(int status, String code, String message, Map<String, Object> details) {
        super(message);
        this.status = status;
        this.code = code;
        this.details = Map.copyOf(details);
    }

    public int status() { return status; }
    public String code() { return code; }
    public Map<String, Object> details() { return details; }

    /** 422 {@code validation_error} с полями в {@code details.fields}. */
    public static AnalysisLaunchException invalid(List<Map<String, String>> fields) {
        return new AnalysisLaunchException(422, "validation_error", "Поля запроса не прошли проверку.",
                Map.of("fields", List.copyOf(fields)));
    }

    public static Map<String, String> field(String path, String code, String message) {
        return Map.of("path", path, "code", code, "message", message);
    }

    public static AnalysisLaunchException noSupportedFiles() {
        return new AnalysisLaunchException(422, "no_supported_files",
                "В Pull Request нет файлов Java или TypeScript для проверки.", Map.of());
    }
}
