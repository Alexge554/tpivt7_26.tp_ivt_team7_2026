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

import java.time.Instant;
import java.util.UUID;

@Data
@Entity
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Table(name = "webhook_deliveries", uniqueConstraints = @UniqueConstraint(name = "uk_webhook_deliveries_analysis_id", columnNames = "analysis_id"))
public class WebhookDelivery {

    @Id
    @NotNull(message = "ID доставки обязателен")
    @Column(name = "delivery_id", updatable = false)
    private UUID deliveryId;

    @NotBlank(message = "Тип события обязателен")
    @Size(max = 50)
    @Column(name = "event", nullable = false, length = 50)
    private String event;

    @Size(max = 50)
    @Column(name = "action", length = 50)
    private String action;

    @Column(name = "received_at", nullable = false, updatable = false)
    private Instant receivedAt;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "analysis_id")
    @ToString.Exclude
    private Analysis analysis;

    @PrePersist
    private void onCreate() {
        if (receivedAt == null) {
            receivedAt = Instant.now();
        }
    }
    @Override
    public final boolean equals(Object other) {
        return EntityIdentity.equals(this, other, WebhookDelivery.class, WebhookDelivery::getDeliveryId);
    }

    @Override
    public final int hashCode() {
        return EntityIdentity.hashCode(this);
    }

}
