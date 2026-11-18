package ru.itmo.courses.user.adapter;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.reactive.TransactionalOperator;

import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import ru.itmo.courses.events.adapter.EventJson;

import java.util.UUID;

@Component
@ConditionalOnProperty(name = "app.messaging.enabled", havingValue = "true")
@RequiredArgsConstructor
@Slf4j
public class ReactiveOutboxPublisher {
    private final DatabaseClient database;
    private final TransactionalOperator transaction;
    private final KafkaTemplate<String, String> kafka;
    private final EventJson json;

    @Scheduled(fixedDelayString = "${app.outbox.delay:2000}")
    public void publish() {
        transaction
                .transactional(
                        database.sql(
                                        "SELECT id,topic,payload FROM event_outbox WHERE"
                                            + " published_at IS NULL ORDER BY created_at,id LIMIT"
                                            + " 50 FOR UPDATE SKIP LOCKED")
                                .map(
                                        (row, meta) ->
                                                new Pending(
                                                        row.get("id", UUID.class),
                                                        row.get("topic", String.class),
                                                        row.get("payload", String.class)))
                                .all()
                                .concatMap(
                                        row ->
                                                Mono.fromCallable(
                                                                () ->
                                                                        kafka.send(
                                                                                row.topic(),
                                                                                Long.toString(
                                                                                        json.decode(
                                                                                                        row
                                                                                                                .payload())
                                                                                                .recipientId()),
                                                                                row.payload()))
                                                        .subscribeOn(Schedulers.boundedElastic())
                                                        .flatMap(Mono::fromFuture)
                                                        .then(
                                                                database.sql(
                                                                                "UPDATE"
                                                                                    + " event_outbox"
                                                                                    + " SET published_at=now()"
                                                                                    + " WHERE"
                                                                                    + " id=:id")
                                                                        .bind("id", row.id())
                                                                        .fetch()
                                                                        .rowsUpdated())))
                .then()
                .publishOn(Schedulers.boundedElastic())
                .onErrorResume(
                        ex -> {
                            log.warn(
                                    "Отправка user outbox отложена: {}",
                                    ex.getClass().getSimpleName());
                            kafka.getProducerFactory().reset();
                            return Mono.empty();
                        })
                .block();
    }

    record Pending(UUID id, String topic, String payload) {}
}
