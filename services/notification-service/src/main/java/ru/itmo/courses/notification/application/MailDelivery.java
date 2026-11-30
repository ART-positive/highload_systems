package ru.itmo.courses.notification.application;

public interface MailDelivery {
    void send(NotificationStore.PendingMail mail);
}
