package ru.itmo.courses.events.adapter;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.concurrent.TimeUnit;

@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnExpression(
        "${app.messaging.enabled:false} and ${app.outbox.jdbc:false}")
@RequiredArgsConstructor
@Slf4j
public class JdbcOutboxPublisher {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final KafkaTemplate<String, String> kafka;
    private final EventJson json;

    @Scheduled(fixedDelayString = "${app.outbox.delay:2000}")
    public void publish() {
        transaction.executeWithoutResult(
                status -> {
                    var rows =
                            jdbc.queryForList(
                                    "SELECT id,topic,payload FROM event_outbox WHERE published_at"
                                        + " IS NULL ORDER BY created_at,id LIMIT 50 FOR UPDATE SKIP"
                                        + " LOCKED");
                    for (var row : rows) {
                        try {
                            var event = json.decode((String) row.get("payload"));
                            kafka.send(
                                            (String) row.get("topic"),
                                            Long.toString(event.recipientId()),
                                            (String) row.get("payload"))
                                    .get(5, TimeUnit.SECONDS);
                            jdbc.update(
                                    "UPDATE event_outbox SET published_at=now() WHERE id=?",
                                    row.get("id"));
                        } catch (Exception ex) {
                            if (ex instanceof InterruptedException)
                                Thread.currentThread().interrupt();
                            log.warn("Отправка outbox отложена: {}", ex.getClass().getSimpleName());
                            // После полного перезапуска Docker IP брокеров может измениться.
                            kafka.getProducerFactory().reset();
                            break;
                        }
                    }
                });
    }
}
