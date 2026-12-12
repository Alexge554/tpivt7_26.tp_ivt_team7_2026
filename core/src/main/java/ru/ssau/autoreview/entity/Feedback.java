package ru.ssau.autoreview.entity;

import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;


import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.time.Instant;
import java.util.UUID;

import ru.ssau.autoreview.entity.enums.FeedbackType;
import ru.ssau.autoreview.entity.enums.FixCheck;

@Data
@Entity
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Table(
        name = "feedback",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_feedback_finding_id",
                columnNames = "finding_id"
        )
)
public class Feedback {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @NotNull(message = "Замечание обязательно")
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "finding_id", nullable = false)
    @ToString.Exclude
    private Finding finding;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "author_id")
    @ToString.Exclude
    private User author;

    @NotNull(message = "Тип отметки обязателен")
    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 14)
    private FeedbackType type;

    @Size(max = 500)
    @Column(name = "comment", length = 500)
    private String comment;

    @Enumerated(EnumType.STRING)
    @Column(name = "fix_status", length = 11)
    private FixCheck fixStatus;

    @Column(name = "fix_checked_at")
    private Instant fixCheckedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "fix_checked_analysis_id")
    @ToString.Exclude
    private Analysis fixCheckedAnalysis;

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
        return EntityIdentity.equals(this, other, Feedback.class, Feedback::getId);
    }

    @Override
    public final int hashCode() {
        return EntityIdentity.hashCode(this);
    }

}
