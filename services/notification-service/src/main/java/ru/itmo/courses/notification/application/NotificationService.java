package ru.itmo.courses.notification.application;

import ru.itmo.courses.events.domain.IntegrationEvent;
import ru.itmo.courses.notification.domain.Notification;

import java.util.*;
import java.util.function.Consumer;

public class NotificationService {
    private static final System.Logger LOGGER =
            System.getLogger(NotificationService.class.getName());
    private final NotificationStore store;
    private final MailDelivery mail;
    private final Optional<MailDelivery> mailpit;

    public NotificationService(
            NotificationStore store, MailDelivery mail, Optional<MailDelivery> mailpit) {
        this.store = store;
        this.mail = mail;
        this.mailpit = mailpit;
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
        for (var message : store.pendingMail(mailpit.isPresent())) {
            if (!message.emailSent()) {
                deliver(message, mail, store::mailSent);
            }
            if (mailpit.isPresent() && !message.mailpitSent()) {
                deliver(message, mailpit.get(), store::mailpitSent);
            }
        }
    }

    private void deliver(
            NotificationStore.PendingMail message,
            MailDelivery delivery,
            Consumer<UUID> completed) {
        try {
            delivery.send(message);
            completed.accept(message.id());
        } catch (Exception ex) {
            LOGGER.log(
                    System.Logger.Level.WARNING,
                    "Отправка письма отложена: " + ex.getMessage(),
                    ex);
            store.mailFailed(message.id());
        }
    }
}
