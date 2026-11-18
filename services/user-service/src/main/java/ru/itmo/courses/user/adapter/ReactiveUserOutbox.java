package ru.itmo.courses.user.adapter;

import lombok.RequiredArgsConstructor;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;

import reactor.core.publisher.Mono;

import ru.itmo.courses.events.adapter.EventJson;
import ru.itmo.courses.events.domain.IntegrationEvent;
import ru.itmo.courses.user.application.UserEvents;
import ru.itmo.courses.user.model.AppUser;

@Component
@RequiredArgsConstructor
public class ReactiveUserOutbox implements UserEvents {
    private final DatabaseClient database;
    private final EventJson json;

    public Mono<Void> changed(AppUser user) {
        var event =
                IntegrationEvent.create(
                        "USER_CHANGED",
                        user.getId(),
                        user.getEmail(),
                        "Контакт пользователя обновлён");
        return database.sql(
                        "INSERT INTO event_outbox(id,topic,payload)"
                                + " VALUES(:id,'user-events',:payload)")
                .bind("id", event.eventId())
                .bind("payload", json.encode(event))
                .fetch()
                .rowsUpdated()
                .then();
    }
}
