package ru.itmo.courses.notification.application;

import ru.itmo.courses.events.domain.IntegrationEvent;
import ru.itmo.courses.notification.domain.Notification;

import java.util.*;

public class NotificationService {
    private final NotificationStore store;
    private final MailDelivery mail;

    public NotificationService(NotificationStore store, MailDelivery mail) {
        this.store = store;
        this.mail = mail;
    }

    public void accept(IntegrationEvent event) {
        store.accept(event);
    }

    public List<Notification> list(long userId, int page, int size) {
        if (page < 0 || size < 1 || size > 50)
            throw new IllegalArgumentException("Размер страницы от 1 до 50");
        return store.list(userId, Math.multiplyExact((long) page, size), size);
    }

    public void markRead(UUID id, long userId) {
        if (!store.markRead(id, userId))
            throw new ru.itmo.courses.common.exception.NotFoundException("Уведомление не найдено");
    }

    public void deliverMail() {
        for (var message : store.pendingMail()) {
            try {
                mail.send(message);
                store.mailSent(message.id());
            } catch (Exception ex) {
                store.mailFailed(message.id());
            }
        }
    }
}
