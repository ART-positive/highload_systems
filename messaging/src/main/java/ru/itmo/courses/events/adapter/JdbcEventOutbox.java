package ru.itmo.courses.events.adapter;

import lombok.RequiredArgsConstructor;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import ru.itmo.courses.events.application.EventOutbox;
import ru.itmo.courses.events.domain.IntegrationEvent;

@Component
@ConditionalOnProperty(name = "app.outbox.jdbc", havingValue = "true")
@RequiredArgsConstructor
public class JdbcEventOutbox implements EventOutbox {
    private final JdbcTemplate jdbc;
    private final EventJson json;

    @Override
    public void append(String topic, IntegrationEvent event) {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Outbox требует транзакцию");
        jdbc.update(
                "INSERT INTO event_outbox(id,topic,payload) VALUES (?,?,?)",
                event.eventId(),
                topic,
                json.encode(event));
    }
}
