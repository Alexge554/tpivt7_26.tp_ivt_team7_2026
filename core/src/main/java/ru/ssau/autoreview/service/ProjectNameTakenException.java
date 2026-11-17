package ru.ssau.autoreview.service;

/** У пользователя уже есть проект с таким названием (без учёта регистра) — 409 {@code conflict}. */
public class ProjectNameTakenException extends RuntimeException {
    public ProjectNameTakenException() {
        super("Проект с таким названием уже есть");
    }
}
