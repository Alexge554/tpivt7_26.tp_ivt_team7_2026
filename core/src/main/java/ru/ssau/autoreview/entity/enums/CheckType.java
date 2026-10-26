package ru.ssau.autoreview.entity.enums;

import com.fasterxml.jackson.annotation.JsonValue;

public enum CheckType {
    STATIC("static"), LLM("llm");

    private final String value;

    CheckType(String value) { this.value = value; }

    @JsonValue
    public String value() { return value; }

    public static CheckType fromValue(String value) {
        for (CheckType type : values()) {
            if (type.value.equals(value)) return type;
        }
        throw new IllegalArgumentException("Неизвестный тип проверки: " + value);
    }
}
