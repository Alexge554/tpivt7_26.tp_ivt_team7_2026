package ru.ssau.autoreview.entity;

import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import ru.ssau.autoreview.entity.enums.Severity;
import ru.ssau.autoreview.entity.enums.SuppressionReason;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Data
@Entity
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Table(name = "findings", uniqueConstraints = @UniqueConstraint(name = "uk_findings_analysis_rule_file_line", columnNames = {
        "analysis_id",
        "rule_id",
        "file_id",
        "line_start",
        "column_start"
}))
public class Finding {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @NotNull(message = "Анализ обязателен")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "analysis_id", nullable = false)
    @ToString.Exclude
    private Analysis analysis;

    @NotNull(message = "Файл анализа обязателен")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "file_id", nullable = false)
    @ToString.Exclude
    private AnalysisFile file;

    @NotNull(message = "Правило обязательно")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "rule_id", nullable = false)
    @ToString.Exclude
    private Rule rule;

    @NotNull(message = "Серьёзность замечания обязательна")
    @Enumerated(EnumType.STRING)
    @Column(name = "severity", nullable = false, length = 8)
    private Severity severity;

    @Generated(event = { EventType.INSERT, EventType.UPDATE })
    @Column(name = "severity_rank", nullable = false, insertable = false, updatable = false)
    private Short severityRank;

    @NotNull(message = "Уверенность обязательна")
    @DecimalMin("0.00")
    @DecimalMax("1.00")
    @Digits(integer = 1, fraction = 2)
    @Column(name = "confidence", nullable = false, precision = 3, scale = 2)
    private BigDecimal confidence = new BigDecimal("1.00");

    @Column(name = "verified")
    private Boolean verified;

    @Positive
    @Column(name = "line_start", nullable = false)
    private int lineStart;

    @Positive
    @Column(name = "line_end", nullable = false)
    private int lineEnd;

    @PositiveOrZero
    @Column(name = "column_start", nullable = false)
    private int columnStart;

    @Positive
    @Column(name = "complexity")
    private Integer complexity;

    @NotNull(message = "Фрагмент кода обязателен")
    @Size(max = 200)
    @Column(name = "snippet", nullable = false, length = 200)
    private String snippet;

    @NotBlank(message = "Описание проблемы обязательно")
    @Column(name = "message", nullable = false, columnDefinition = "text")
    private String message;

    @NotNull(message = "Рекомендация обязательна")
    @Column(name = "recommendation", nullable = false, columnDefinition = "text")
    private String recommendation;

    @Column(name = "suggested_fix", columnDefinition = "text")
    private String suggestedFix;

    @Column(name = "suppressed", nullable = false)
    private boolean suppressed;

    @Enumerated(EnumType.STRING)
    @Column(name = "suppression_reason", length = 8)
    private SuppressionReason suppressionReason;

    @Column(name = "found_again", nullable = false)
    private boolean foundAgain;

    @NotNull(message = "Отпечаток замечания обязателен")
    @Pattern(regexp = "[0-9a-f]{64}")
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "fingerprint", nullable = false, columnDefinition = "char(64)")
    private String fingerprint;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    private void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }
    @Override
    public final boolean equals(Object other) {
        return EntityIdentity.equals(this, other, Finding.class, Finding::getId);
    }

    @Override
    public final int hashCode() {
        return EntityIdentity.hashCode(this);
    }

}
