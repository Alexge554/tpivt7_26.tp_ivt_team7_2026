package ru.ssau.autoreview.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.ssau.autoreview.entity.WebhookDelivery;

import java.util.UUID;

public interface WebhookDeliveryRepository
        extends JpaRepository<WebhookDelivery, UUID> {
}
