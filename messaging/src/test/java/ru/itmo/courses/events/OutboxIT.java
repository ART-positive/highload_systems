package ru.itmo.courses.events;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;

import ru.itmo.courses.events.adapter.*;
import ru.itmo.courses.events.domain.IntegrationEvent;

import java.util.concurrent.CompletableFuture;

@Testcontainers
class OutboxIT {
    @Container static PostgreSQLContainer<?> db = new PostgreSQLContainer<>("postgres:17.9-alpine");
    JdbcTemplate jdbc;
    TransactionTemplate tx;
    EventJson json = new EventJson();
    JdbcEventOutbox outbox;
    KafkaTemplate<String, String> kafka;
    JdbcOutboxPublisher publisher;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        var source =
                new DriverManagerDataSource(db.getJdbcUrl(), db.getUsername(), db.getPassword());
        jdbc = new JdbcTemplate(source);
        tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        jdbc.execute("DROP TABLE IF EXISTS event_outbox");
        jdbc.execute(
                "CREATE TABLE event_outbox(id UUID PRIMARY KEY,topic TEXT,payload TEXT,created_at"
                    + " timestamptz DEFAULT now(),published_at timestamptz)");
        outbox = new JdbcEventOutbox(jdbc, json);
        kafka = mock(KafkaTemplate.class);
        when(kafka.getProducerFactory()).thenReturn(mock(org.springframework.kafka.core.ProducerFactory.class));
        publisher = new JdbcOutboxPublisher(jdbc, tx, kafka, json);
    }

    @Test
    void requiresTransactionAndRollsBackWithBusinessWrite() {
        var event = IntegrationEvent.create("ENROLLED", 1, null, "Запись");
        assertThatThrownBy(() -> outbox.append("course-events", event))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(
                        () ->
                                tx.executeWithoutResult(
                                        status -> {
                                            outbox.append("course-events", event);
                                            throw new IllegalStateException("rollback");
                                        }))
                .isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM event_outbox", Long.class)).isZero();
    }

    @Test
    void failureKeepsPendingAndAckMarksPublished() {
        var event = IntegrationEvent.create("ENROLLED", 1, null, "Запись");
        tx.executeWithoutResult(status -> outbox.append("course-events", event));
        when(kafka.send(anyString(), anyString(), anyString()))
                .thenReturn(
                        CompletableFuture.failedFuture(new IllegalStateException("broker down")));
        publisher.publish();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM event_outbox WHERE published_at IS NULL",
                                Long.class))
                .isEqualTo(1);
        when(kafka.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(null));
        publisher.publish();
        publisher.publish();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM event_outbox WHERE published_at IS NOT NULL",
                                Long.class))
                .isEqualTo(1);
        verify(kafka, times(2)).send(eq("course-events"), eq("1"), anyString());
        assertThat(json.decode(json.encode(event))).isEqualTo(event);
        assertThatThrownBy(() -> new IntegrationEvent(null, 2, null, 0, null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
