package ru.itmo.courses.notification.domain;

import java.time.Instant;
import java.util.UUID;

public record Notification(
        UUID id,
        long recipientId,
        String type,
        String message,
        Instant createdAt,
        Instant readAt,
        Instant emailSentAt,
        Instant mailpitSentAt,
        int emailAttempts) {}
