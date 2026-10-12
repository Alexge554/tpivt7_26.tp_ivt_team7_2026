package ru.ssau.autoreview.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;
import ru.ssau.autoreview.entity.enums.FixStatus;

import java.time.Instant;
import java.util.UUID;

@Data
@Entity
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Table(name = "fixes")
public class Fix {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @NotNull(message = "Замечание обязательно")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "finding_id", nullable = false)
    @ToString.Exclude
    private Finding finding;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "requested_by")
    @ToString.Exclude
    private User requestedBy;

    @NotNull(message = "Статус исправления обязателен")
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 12)
    private FixStatus status;

    @Column(name = "diff", columnDefinition = "text")
    private String diff;

    @NotBlank(message = "Пояснение результата обязательно")
    @Column(name = "message", nullable = false, columnDefinition = "text")
    private String message;

    @NotBlank(message = "Название модели обязательно")
    @Size(max = 100)
    @Column(name = "llm_model", nullable = false, length = 100)
    private String llmModel;

    @NotBlank(message = "Версия промпта обязательна")
    @Size(max = 20)
    @Column(name = "prompt_version", nullable = false, length = 20)
    private String promptVersion;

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
        return EntityIdentity.equals(this, other, Fix.class, Fix::getId);
    }

    @Override
    public final int hashCode() {
        return EntityIdentity.hashCode(this);
    }

}
