package ru.ssau.autoreview.entity.enums;

/** Решение команды по отметке пользователя (регламент разбора обратной связи, #120). */
public enum ReviewStatus {
    rule_bug,
    message,
    requirements,
    user_wrong,
    duplicate
}
