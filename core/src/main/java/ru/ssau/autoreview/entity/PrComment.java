package ru.ssau.autoreview.entity;

import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import ru.ssau.autoreview.entity.enums.PrCommentKind;

import java.time.Instant;
import java.util.UUID;

@Data
@Entity
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Table(
        name = "pr_comments",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_pr_comments_github_comment_id",
                columnNames = "github_comment_id"
        )
)
public class PrComment {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @NotBlank(message = "Репозиторий обязателен")
    @Size(max = 200)
    @Column(name = "repo_full_name", nullable = false, length = 200)
    private String repoFullName;

    @NotNull(message = "Номер Pull Request обязателен")
    @Positive
    @Column(name = "pr_number", nullable = false)
    private Integer prNumber;

    @NotNull(message = "Вид комментария обязателен")
    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 7)
    private PrCommentKind kind;

    @Pattern(regexp = "[0-9a-f]{64}")
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "fingerprint", columnDefinition = "char(64)")
    private String fingerprint;

    @NotNull(message = "ID комментария GitHub обязателен")
    @Positive
    @Column(name = "github_comment_id", nullable = false)
    private Long githubCommentId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "last_analysis_id")
    @ToString.Exclude
    private Analysis lastAnalysis;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Generated(event = { EventType.INSERT, EventType.UPDATE })
    @Column(
            name = "updated_at",
            nullable = false,
            insertable = false,
            updatable = false
    )
    private Instant updatedAt;

    @PrePersist
    private void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }
    @Override
    public final boolean equals(Object other) {
        return EntityIdentity.equals(this, other, PrComment.class, PrComment::getId);
    }

    @Override
    public final int hashCode() {
        return EntityIdentity.hashCode(this);
    }

}
