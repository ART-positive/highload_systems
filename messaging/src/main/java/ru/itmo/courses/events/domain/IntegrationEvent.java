package ru.itmo.courses.events.domain;

import java.time.Instant;
import java.util.UUID;

public record IntegrationEvent(
        UUID eventId,
        int version,
        String type,
        long recipientId,
        String email,
        String message,
        Instant occurredAt) {
    public IntegrationEvent {
        if (eventId == null
                || version != 1
                || type == null
                || recipientId <= 0
                || message == null
                || occurredAt == null)
            throw new IllegalArgumentException("Некорректное событие версии 1");
    }

    public static IntegrationEvent create(
            String type, long recipientId, String email, String message) {
        return new IntegrationEvent(
                UUID.randomUUID(), 1, type, recipientId, email, message, Instant.now());
    }
}
