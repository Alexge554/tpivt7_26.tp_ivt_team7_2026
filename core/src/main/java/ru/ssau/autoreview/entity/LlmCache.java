package ru.ssau.autoreview.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import ru.ssau.autoreview.entity.enums.LlmPurpose;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;

@Data
@Entity
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Table(name = "llm_cache")
public class LlmCache {

    @Id
    @NotNull(message = "Ключ кэша обязателен")
    @Pattern(regexp = "[0-9a-f]{64}")
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(
            name = "cache_key",
            columnDefinition = "char(64)",
            updatable = false
    )
    private String cacheKey;

    @NotNull(message = "Правило обязательно")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "rule_id", nullable = false)
    @ToString.Exclude
    private Rule rule;

    @NotNull(message = "Назначение запроса обязательно")
    @Enumerated(EnumType.STRING)
    @Column(name = "purpose", nullable = false, length = 8)
    private LlmPurpose purpose;

    @NotBlank(message = "Версия промпта обязательна")
    @Size(max = 20)
    @Column(name = "prompt_version", nullable = false, length = 20)
    private String promptVersion;

    @NotBlank(message = "Название модели обязательно")
    @Size(max = 100)
    @Column(name = "model", nullable = false, length = 100)
    private String model;

    @NotNull(message = "Ответ модели обязателен")
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "response", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> response;

    @PositiveOrZero
    @Column(name = "hit_count", nullable = false)
    private int hitCount;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "last_hit_at")
    private Instant lastHitAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @PrePersist
    private void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }

        if (expiresAt == null) {
            expiresAt = createdAt.plus(30, ChronoUnit.DAYS);
        }
    }
    @Override
    public final boolean equals(Object other) {
        return EntityIdentity.equals(this, other, LlmCache.class, LlmCache::getCacheKey);
    }

    @Override
    public final int hashCode() {
        return EntityIdentity.hashCode(this);
    }

}
