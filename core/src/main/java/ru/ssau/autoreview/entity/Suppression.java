package ru.ssau.autoreview.entity;


import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Data
@Entity
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Table(
        name = "suppressions",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_suppressions_project_rule_fingerprint",
                        columnNames = {
                                "project_id",
                                "rule_id",
                                "fingerprint"
                        }
                ),
                @UniqueConstraint(
                        name = "uk_suppressions_source_feedback_id",
                        columnNames = "source_feedback_id"
                )
        }
)
public class Suppression {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @NotNull(message = "Проект обязателен")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "project_id", nullable = false)
    @ToString.Exclude
    private Project project;

    @NotNull(message = "Правило обязательно")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "rule_id", nullable = false)
    @ToString.Exclude
    private Rule rule;

    @NotNull(message = "Отпечаток замечания обязателен")
    @Pattern(regexp = "[0-9a-f]{64}")
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "fingerprint", nullable = false, columnDefinition = "char(64)")
    private String fingerprint;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_feedback_id")
    @ToString.Exclude
    private Feedback sourceFeedback;

    @Size(max = 500)
    @Column(name = "comment", length = 500)
    private String comment;

    @Size(max = 1024)
    @Column(name = "file_path", length = 1024)
    private String filePath;

    @Size(max = 200)
    @Column(name = "snippet", length = 200)
    private String snippet;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by")
    @ToString.Exclude
    private User createdBy;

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
        return EntityIdentity.equals(this, other, Suppression.class, Suppression::getId);
    }

    @Override
    public final int hashCode() {
        return EntityIdentity.hashCode(this);
    }

}
