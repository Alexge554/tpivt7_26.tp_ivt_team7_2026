package ru.ssau.autoreview.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;
import ru.ssau.autoreview.entity.enums.ReviewStatus;

/** Решение команды по отметке пользователя; ключ — ID отметки (#121). */
@Data
@Entity
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "feedback_reviews")
public class FeedbackReview {
    @Id
    @Column(name = "feedback_id", nullable = false)
    private UUID feedbackId;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 12)
    private ReviewStatus status;

    @Size(max = 300)
    @Column(name = "issue_url", length = 300)
    private String issueUrl;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reviewer_id")
    @ToString.Exclude
    private User reviewer;

    @Column(name = "reviewed_at", nullable = false)
    private Instant reviewedAt;

    public FeedbackReview(UUID feedbackId) {
        this.feedbackId = feedbackId;
    }

    @Override
    public final boolean equals(Object other) {
        return other instanceof FeedbackReview review && feedbackId != null && feedbackId.equals(review.feedbackId);
    }

    @Override
    public final int hashCode() {
        return FeedbackReview.class.hashCode();
    }
}
