package ru.itmo.courses.events.application;

import ru.itmo.courses.events.domain.IntegrationEvent;

public interface EventOutbox {
    void append(String topic, IntegrationEvent event);
}
