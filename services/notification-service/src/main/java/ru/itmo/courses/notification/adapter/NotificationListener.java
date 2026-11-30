package ru.itmo.courses.notification.adapter;

import lombok.RequiredArgsConstructor;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import ru.itmo.courses.events.adapter.EventJson;
import ru.itmo.courses.notification.application.NotificationService;

@Component
@RequiredArgsConstructor
public class NotificationListener {
    private final NotificationService service;
    private final EventJson json;

    @KafkaListener(
            topics = {"user-events", "course-events", "file-events"},
            groupId = "notifications-v1")
    public void receive(String payload) {
        service.accept(json.decode(payload));
    }

    @Scheduled(fixedDelayString = "${app.mail.delay:5000}")
    public void deliverMail() {
        service.deliverMail();
    }
}
