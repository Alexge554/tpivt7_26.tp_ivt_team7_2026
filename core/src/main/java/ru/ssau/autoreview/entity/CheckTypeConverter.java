package ru.ssau.autoreview.entity;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import ru.ssau.autoreview.entity.enums.CheckType;

@Converter
public class CheckTypeConverter implements AttributeConverter<CheckType, String> {
    public String convertToDatabaseColumn(CheckType value) {
        return value == null ? null : value.value();
    }

    public CheckType convertToEntityAttribute(String value) {
        return value == null ? null : CheckType.fromValue(value);
    }
}
