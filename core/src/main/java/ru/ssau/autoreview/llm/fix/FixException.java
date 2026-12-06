package ru.ssau.autoreview.llm.fix;

/** Запрос исправления отклонён: HTTP-статус и код ошибки из контракта API. */
public class FixException extends RuntimeException {
    private final int status;
    private final String code;

    public FixException(int status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public int status() { return status; }
    public String code() { return code; }
}
