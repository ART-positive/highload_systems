package ru.itmo.courses.notification;

import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.*;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.kafka.KafkaContainer;

import ru.itmo.courses.events.adapter.EventJson;
import ru.itmo.courses.events.domain.IntegrationEvent;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

@SpringBootTest(
        properties = {
            "spring.config.location=file:../../config-repo/application.yml,file:../../config-repo/notification-service.yml",
            "spring.cloud.config.enabled=false",
            "eureka.client.enabled=false",
            "server.port=0",
            "app.mail.delay=3600000",
            "app.gateway.token=test-notification-gateway-secret-32-chars",
            "app.jwt.secret=test-jwt-signing-secret-at-least-32-chars",
            "spring.kafka.admin.auto-create=false",
            "spring.kafka.listener.auto-startup=true"
        })
@Testcontainers
class KafkaDeliveryIT {
    @Container static PostgreSQLContainer<?> db = new PostgreSQLContainer<>("postgres:17.9-alpine");
    @Container static KafkaContainer kafka = new KafkaContainer("apache/kafka:4.1.1");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", db::getJdbcUrl);
        r.add("spring.datasource.username", db::getUsername);
        r.add("spring.datasource.password", db::getPassword);
        r.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers);
    }

    @Autowired KafkaTemplate<String, String> producer;
    @Autowired EventJson json;
    @Autowired JdbcTemplate jdbc;

    @Test
    void duplicateKafkaDeliveryCreatesOneNotificationAndMalformedMessageGoesToDlt()
            throws Exception {
        var event = IntegrationEvent.create("ENROLLED", 1, null, "Kafka notification");
        producer.send("course-events", "1", json.encode(event)).get(15, TimeUnit.SECONDS);
        producer.send("course-events", "1", json.encode(event)).get(15, TimeUnit.SECONDS);
        await().atMost(Duration.ofSeconds(45))
                .untilAsserted(
                        () ->
                                assertThat(
                                                jdbc.queryForObject(
                                                        "SELECT count(*) FROM notification WHERE"
                                                                + " id=?",
                                                        Long.class,
                                                        event.eventId()))
                                        .isEqualTo(1));
        producer.send("course-events", "bad", "invalid-json").get(15, TimeUnit.SECONDS);
        var props = new java.util.HashMap<String, Object>();
        props.put("bootstrap.servers", kafka.getBootstrapServers());
        props.put("group.id", "dlt-check");
        props.put("auto.offset.reset", "earliest");
        try (var consumer =
                new org.apache.kafka.clients.consumer.KafkaConsumer<String, String>(
                        props,
                        new org.apache.kafka.common.serialization.StringDeserializer(),
                        new org.apache.kafka.common.serialization.StringDeserializer())) {
            consumer.subscribe(java.util.List.of("events.DLT"));
            await().atMost(Duration.ofSeconds(45))
                    .until(
                            () -> {
                                for (var record : consumer.poll(Duration.ofSeconds(1)))
                                    if (record.value().equals("invalid-json")) return true;
                                return false;
                            });
        }
    }
}
