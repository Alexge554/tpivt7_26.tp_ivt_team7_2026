package ru.ssau.autoreview.entity;

import java.util.HashMap;
import java.util.Map;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import ru.ssau.autoreview.entity.enums.Platform;
import ru.ssau.autoreview.entity.enums.CheckType;
import ru.ssau.autoreview.entity.enums.RuleCategory;
import ru.ssau.autoreview.entity.enums.Severity;

@Data
@Entity
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Table(name = "rules")
public class Rule {
    @Id
    @NotBlank(message = "ID правила обязателен")
    @Pattern(regexp = "^(SEC|REL|PERF|MNT|A11Y)-[0-9]{3}$")
    @Column(name = "id", nullable = false, length = 10, updatable = false)
    private String id;

    @NotBlank(message = "Название правила обязательно")
    @Size(max = 200)
    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @NotNull(message = "Категория правила обязательна")
    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, length = 16)
    private RuleCategory category;

    @NotEmpty(message = "Укажите хотя бы одну платформу")
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "platforms", nullable = false, columnDefinition = "text[]")
    private Platform[] platforms;

    @NotNull(message = "Серьёзность по умолчанию обязательна")
    @Enumerated(EnumType.STRING)
    @Column(name = "default_severity", nullable = false, length = 8)
    private Severity defaultSeverity;

    @NotNull(message = "Этап реализации обязателен")
    @Min(1)
    @Max(3)
    @Column(name = "stage", nullable = false)
    private Short stage;

    @Size(max = 50)
    @Column(name = "cwe", length = 50)
    private String cwe;

    @Column(name = "enabled_by_default", nullable = false)
    private boolean enabledByDefault = true;

    @NotNull
    @Convert(converter = CheckTypeConverter.class)
    @Column(name = "check_type", nullable = false, length = 6)
    private CheckType checkType = CheckType.STATIC;

    @NotNull(message = "Описание правила не должно быть null")
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "docs", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> docs = new HashMap<>();

    @NotBlank(message = "Версия спецификации обязательна")
    @Size(max = 10)
    @Column(name = "spec_version", nullable = false, length = 10)
    private String specVersion;
    @Override
    public final boolean equals(Object other) {
        return EntityIdentity.equals(this, other, Rule.class, Rule::getId);
    }

    @Override
    public final int hashCode() {
        return EntityIdentity.hashCode(this);
    }

}
