package ru.itmo.courses.notification.application;

import ru.itmo.courses.events.domain.IntegrationEvent;
import ru.itmo.courses.notification.domain.Notification;

import java.util.*;

public interface NotificationStore {
    void accept(IntegrationEvent event);

    List<Notification> list(long userId, long offset, int size);

    boolean markRead(UUID id, long userId);

    List<PendingMail> pendingMail(boolean includeMailpit);

    void mailSent(UUID id);

    void mailpitSent(UUID id);

    void mailFailed(UUID id);

    record PendingMail(
            UUID id,
            String email,
            String type,
            String message,
            boolean emailSent,
            boolean mailpitSent) {}
}
