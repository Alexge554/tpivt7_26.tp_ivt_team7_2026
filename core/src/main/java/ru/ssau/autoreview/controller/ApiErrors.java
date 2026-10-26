package ru.ssau.autoreview.controller;

import java.util.Map;

public final class ApiErrors {
    private ApiErrors() {}

    public static String code(int status) {
        return switch (status) {
            case 400 -> "bad_request";
            case 401 -> "auth_required";
            case 403 -> "forbidden";
            case 404 -> "not_found";
            case 405 -> "method_not_allowed";
            case 409 -> "conflict";
            case 415 -> "unsupported_media_type";
            case 422 -> "validation_error";
            default -> "internal_error";
        };
    }

    public static Map<String, Object> body(String code, String message, Map<String, Object> details) {
        return Map.of("error", Map.of("code", code, "message", message, "details", details));
    }
}
