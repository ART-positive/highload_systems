package ru.itmo.courses.notification;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;

import ru.itmo.courses.common.security.JwtTokens;
import ru.itmo.courses.events.adapter.EventJson;
import ru.itmo.courses.events.domain.IntegrationEvent;
import ru.itmo.courses.notification.adapter.NotificationListener;
import ru.itmo.courses.notification.application.NotificationService;
import ru.itmo.courses.notification.application.NotificationStore;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "spring.config.location=file:../../config-repo/application.yml,file:../../config-repo/notification-service.yml",
            "spring.cloud.config.enabled=false",
            "eureka.client.enabled=false",
            "server.port=0",
            "app.mail.delay=3600000",
            "app.gateway.token=test-notification-gateway-secret-32-chars",
            "app.jwt.secret=test-jwt-signing-secret-at-least-32-chars"
        })
@AutoConfigureWebTestClient
@Testcontainers
class NotificationServiceIT {
    @Container static PostgreSQLContainer<?> db = new PostgreSQLContainer<>("postgres:17.9-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", db::getJdbcUrl);
        r.add("spring.datasource.username", db::getUsername);
        r.add("spring.datasource.password", db::getPassword);
    }

    @Autowired NotificationService service;
    @Autowired NotificationStore store;
    @Autowired NotificationListener listener;
    @Autowired EventJson json;
    @Autowired JdbcTemplate jdbc;
    @Autowired WebTestClient web;
    @Autowired JwtEncoder encoder;
    @MockitoBean JavaMailSender mail;

    WebTestClient user(long id) {
        return web.mutate()
                .defaultHeader("X-Gateway-Token", "test-notification-gateway-secret-32-chars")
                .defaultHeader("Authorization", "Bearer " + JwtTokens.issue(encoder, id, "STUDENT"))
                .build();
    }

    @BeforeEach
    void clear() {
        jdbc.execute("TRUNCATE notification,user_contact,processed_event");
        reset(mail);
    }

    @Test
    void duplicateReplayAndReadOwnership() {
        var event = IntegrationEvent.create("ENROLLED", 1, null, "Вы записаны на курс");
        listener.receive(json.encode(event));
        listener.receive(json.encode(event));
        assertThat(service.list(1, 0, 50)).hasSize(1);
        assertThat(service.list(2, 0, 50)).isEmpty();
        user(2).patch()
                .uri("/api/v1/notifications/" + event.eventId() + "/read")
                .exchange()
                .expectStatus()
                .isNotFound();
        user(1).patch()
                .uri("/api/v1/notifications/" + event.eventId() + "/read")
                .exchange()
                .expectStatus()
                .isNoContent();
        user(1).get()
                .uri("/api/v1/notifications")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$[0].readAt")
                .isNotEmpty();
        user(1).get().uri("/api/v1/notifications?size=51").exchange().expectStatus().isBadRequest();
    }

    @Test
    void lateContactMailRetryAndNoDuplicateSend() {
        var event = IntegrationEvent.create("COURSE_CANCELLED", 1, null, "Курс отменён");
        service.accept(event);
        service.deliverMail();
        verifyNoInteractions(mail);
        service.accept(
                IntegrationEvent.create("USER_CHANGED", 1, "student@example.org", "Контакт"));
        doThrow(new MailSendException("offline"))
                .doNothing()
                .when(mail)
                .send(any(SimpleMailMessage.class));
        service.deliverMail();
        assertThat(service.list(1, 0, 20).getFirst().emailAttempts()).isEqualTo(1);
        jdbc.update("UPDATE notification SET next_attempt_at=now()");
        service.deliverMail();
        service.deliverMail();
        verify(mail, times(2)).send(any(SimpleMailMessage.class));
        assertThat(service.list(1, 0, 20).getFirst().emailSentAt()).isNotNull();
        service.accept(
                new IntegrationEvent(
                        UUID.randomUUID(),
                        1,
                        "USER_CHANGED",
                        1,
                        "old@example.org",
                        "Старый контакт",
                        Instant.now().minusSeconds(500)));
        assertThat(
                        jdbc.queryForObject(
                                "SELECT email FROM user_contact WHERE user_id=1", String.class))
                .isEqualTo("student@example.org");
    }

    @Test
    void mailpitReceivesCopyEvenWhenPrimaryFailsAndIsNotRepeatedOnRetry() {
        service.accept(
                IntegrationEvent.create("USER_CHANGED", 1, "student@example.org", "Контакт"));
        service.accept(IntegrationEvent.create("FILE_UPLOADED", 1, null, "Файл"));
        var primaryCalls = new AtomicInteger();
        var copyCalls = new AtomicInteger();
        var dual =
                new NotificationService(
                        store,
                        message -> {
                            if (primaryCalls.incrementAndGet() == 1)
                                throw new MailSendException("Gmail offline");
                        },
                        Optional.of(message -> copyCalls.incrementAndGet()));

        dual.deliverMail();
        var notification = service.list(1, 0, 20).getFirst();
        assertThat(notification.emailSentAt()).isNull();
        assertThat(notification.mailpitSentAt()).isNotNull();
        jdbc.update("UPDATE notification SET next_attempt_at=now()");
        dual.deliverMail();
        dual.deliverMail();

        assertThat(primaryCalls.get()).isEqualTo(2);
        assertThat(copyCalls.get()).isEqualTo(1);
        assertThat(service.list(1, 0, 20).getFirst().emailSentAt()).isNotNull();
        assertThat(store.pendingMail(true)).isEmpty();
    }

    @Test
    void mailpitRetryDoesNotRepeatSuccessfulPrimaryDelivery() {
        service.accept(
                IntegrationEvent.create("USER_CHANGED", 1, "student@example.org", "Контакт"));
        service.accept(IntegrationEvent.create("FILE_UPLOADED", 1, null, "Файл"));
        var primaryCalls = new AtomicInteger();
        var copyCalls = new AtomicInteger();
        var dual =
                new NotificationService(
                        store,
                        message -> primaryCalls.incrementAndGet(),
                        Optional.of(
                                message -> {
                                    if (copyCalls.incrementAndGet() == 1)
                                        throw new MailSendException("Mailpit offline");
                                }));

        dual.deliverMail();
        var notification = service.list(1, 0, 20).getFirst();
        assertThat(notification.emailSentAt()).isNotNull();
        assertThat(notification.mailpitSentAt()).isNull();
        jdbc.update("UPDATE notification SET next_attempt_at=now()");
        dual.deliverMail();
        dual.deliverMail();

        assertThat(primaryCalls.get()).isEqualTo(1);
        assertThat(copyCalls.get()).isEqualTo(2);
        assertThat(service.list(1, 0, 20).getFirst().mailpitSentAt()).isNotNull();
        assertThat(store.pendingMail(true)).isEmpty();
    }
}
