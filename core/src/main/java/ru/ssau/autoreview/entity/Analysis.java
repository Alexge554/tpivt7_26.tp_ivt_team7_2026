package ru.ssau.autoreview.entity;

import jakarta.persistence.*;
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
import ru.ssau.autoreview.entity.enums.AnalysisSource;
import ru.ssau.autoreview.entity.enums.AnalysisStage;
import ru.ssau.autoreview.entity.enums.AnalysisStatus;
import ru.ssau.autoreview.entity.enums.LlmProviderKind;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Data
@Entity
@AllArgsConstructor
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "analyses")
public class Analysis {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "project_id")
    @ToString.Exclude
    private Project project;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_id")
    @ToString.Exclude
    private User owner;

    @NotNull(message = "Источник анализа обязателен")
    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = 6, updatable = false)
    private AnalysisSource source;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 9)
    private AnalysisStatus status = AnalysisStatus.queued;

    @Enumerated(EnumType.STRING)
    @Column(name = "stage", length = 6)
    private AnalysisStage stage;

    @PositiveOrZero
    @Column(name = "files_total", nullable = false)
    private int filesTotal;

    @PositiveOrZero
    @Column(name = "files_done", nullable = false)
    private int filesDone;

    @NotNull(message = "Настройки анализа обязательны")
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "settings", nullable = false, updatable = false, columnDefinition = "jsonb")
    private Map<String, Object> settings = new HashMap<>();

    @Column(name = "llm_enabled", nullable = false, updatable = false)
    private boolean llmEnabled;

    @Column(name = "llm_consent", nullable = false, updatable = false)
    private boolean llmConsent;

    @Enumerated(EnumType.STRING)
    @Column(name = "llm_provider_kind", length = 5, updatable = false)
    private LlmProviderKind llmProviderKind;

    @Column(name = "llm_available")
    private Boolean llmAvailable;

    @PositiveOrZero
    @Column(name = "llm_requests", nullable = false)
    private int llmRequests;

    @PositiveOrZero
    @Column(name = "llm_cache_hits", nullable = false)
    private int llmCacheHits;

    // Версии и сводка результатов

    @NotNull
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "versions", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> versions = new HashMap<>();

    @NotNull
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "summary", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> summary = new HashMap<>();

    // Данные Pull Request

    @Size(max = 200)
    @Column(name = "repo_full_name", length = 200, updatable = false)
    private String repoFullName;

    @Positive
    @Column(name = "pr_number", updatable = false)
    private Integer prNumber;

    @Size(max = 512)
    @Column(name = "pr_title", length = 512, updatable = false)
    private String prTitle;

    @Pattern(regexp = "[0-9a-f]{40}")
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "head_sha", columnDefinition = "char(40)", updatable = false)
    private String headSha;

    // Информация об ошибке

    @Size(max = 50)
    @Column(name = "error_code", length = 50)
    private String errorCode;

    @Column(name = "error_message", columnDefinition = "text")
    private String errorMessage;

    // Даты

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "code_deleted_at")
    private Instant codeDeletedAt;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @PrePersist
    private void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }

        if (expiresAt == null) {
            expiresAt = createdAt.plus(90, ChronoUnit.DAYS);
        }
    }

    @Override
    public final boolean equals(Object other) {
        return EntityIdentity.equals(this, other, Analysis.class, Analysis::getId);
    }

    @Override
    public final int hashCode() {
        return EntityIdentity.hashCode(this);
    }

}
