package ru.itmo.courses.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.validation.ConstraintViolationException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import ru.itmo.courses.events.adapter.EventJson;
import ru.itmo.courses.user.adapter.ReactiveOutboxPublisher;
import ru.itmo.courses.user.dto.*;
import ru.itmo.courses.user.model.*;
import ru.itmo.courses.user.repository.UserRepository;
import ru.itmo.courses.user.service.UserService;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "spring.config.location=file:../../config-repo/application.yml,file:../../config-repo/user-service.yml",
            "app.gateway.token=test-user-gateway-token-at-least-32-characters",
            "app.jwt.secret=test-jwt-signing-secret-at-least-32-characters",
            "app.bootstrap.enabled=false",
            "spring.cloud.config.enabled=false",
            "eureka.client.enabled=false",
            "server.port=0"
        })
@AutoConfigureWebTestClient
@Testcontainers
class UserServiceIT {
    @Container
    static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>("postgres:17.9-alpine");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add(
                "spring.r2dbc.url",
                () ->
                        "r2dbc:postgresql://"
                                + DB.getHost()
                                + ":"
                                + DB.getFirstMappedPort()
                                + "/"
                                + DB.getDatabaseName());
        registry.add("spring.r2dbc.username", DB::getUsername);
        registry.add("spring.r2dbc.password", DB::getPassword);
        registry.add("spring.flyway.url", DB::getJdbcUrl);
        registry.add("spring.flyway.user", DB::getUsername);
        registry.add("spring.flyway.password", DB::getPassword);
    }

    @Autowired org.springframework.security.oauth2.jwt.JwtEncoder jwtEncoder;
    @Autowired WebTestClient web;
    @Autowired DatabaseClient database;
    @Autowired UserRepository repository;
    @Autowired UserService service;
    @Autowired TransactionalOperator transaction;
    @Autowired EventJson eventJson;

    @BeforeEach
    void clear() {
        web =
                web.mutate()
                        .defaultHeader(
                                "Authorization",
                                "Bearer "
                                        + ru.itmo.courses.common.security.JwtTokens.issue(
                                                jwtEncoder, 1, "SUPERVISOR"))
                        .defaultHeader(
                                "X-Gateway-Token", "test-user-gateway-token-at-least-32-characters")
                        .build();
        database.sql("TRUNCATE event_outbox,app_user RESTART IDENTITY")
                .fetch()
                .rowsUpdated()
                .block(Duration.ofSeconds(5));
    }

    @Test
    void rejectsDirectRequestsIncludingInternalApiAndHealth() {
        var direct =
                web.mutate().defaultHeaders(headers -> headers.remove("X-Gateway-Token")).build();
        for (String path : List.of("/api/v1/users", "/v3/api-docs", "/actuator/health")) {
            direct.get().uri(path).exchange().expectStatus().isForbidden();
            direct.get()
                    .uri(path)
                    .header("X-Gateway-Token", "forged")
                    .header("X-Forwarded-For", "127.0.0.1")
                    .exchange()
                    .expectStatus()
                    .isForbidden();
        }
        direct.put()
                .uri("/internal/users/1/reference?role=STUDENT")
                .exchange()
                .expectStatus()
                .isForbidden();
    }

    @Test
    void crudPaginationAndNormalization() {
        web.get()
                .uri("/api/v1/users")
                .exchange()
                .expectStatus()
                .isOk()
                .expectHeader()
                .valueEquals("X-Total-Count", "0")
                .expectBody()
                .json("[]");
        UserResponse user = create("USER@Example.org");
        assertThat(user.email()).isEqualTo("user@example.org");
        web.get()
                .uri("/api/v1/users/" + user.id())
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.role")
                .isEqualTo("STUDENT");
        web.get()
                .uri("/api/v1/users?size=1")
                .exchange()
                .expectStatus()
                .isOk()
                .expectHeader()
                .valueEquals("X-Total-Count", "1")
                .expectBody()
                .jsonPath("$.length()")
                .isEqualTo(1);
        web.put()
                .uri("/api/v1/users/" + user.id())
                .bodyValue(body("updated@example.org", UserRole.ADMIN, false))
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.active")
                .isEqualTo(false);
        web.delete()
                .uri("/api/v1/users/" + user.id())
                .exchange()
                .expectStatus()
                .isNoContent()
                .expectBody()
                .isEmpty();
        web.get().uri("/api/v1/users/" + user.id()).exchange().expectStatus().isNotFound();
        web.put()
                .uri("/api/v1/users/999")
                .bodyValue(body("x@example.org", UserRole.STUDENT, true))
                .exchange()
                .expectStatus()
                .isNotFound();
        web.delete().uri("/api/v1/users/999").exchange().expectStatus().isNotFound();
    }

    @Test
    void validatesDtoEntityDatabaseAndPageSize() {
        create("s@example.org");
        web.post()
                .uri("/api/v1/users")
                .bodyValue(createBody("s@example.org", UserRole.STUDENT, true))
                .exchange()
                .expectStatus()
                .isEqualTo(409);
        web.post()
                .uri("/api/v1/users")
                .bodyValue(
                        Map.of("fullName", "", "email", "bad", "role", "STUDENT", "active", true))
                .exchange()
                .expectStatus()
                .isBadRequest()
                .expectBody()
                .jsonPath("$.errors.email")
                .exists();
        for (int size : List.of(0, 51, -1))
            web.get().uri("/api/v1/users?size=" + size).exchange().expectStatus().isBadRequest();
        web.get().uri("/api/v1/users?page=-1").exchange().expectStatus().isBadRequest();
        web.get().uri("/api/v1/users/0").exchange().expectStatus().isBadRequest();
        web.post()
                .uri("/api/v1/users")
                .bodyValue(Map.of("role", "UNKNOWN"))
                .exchange()
                .expectStatus()
                .isBadRequest();
        StepVerifier.create(repository.save(new AppUser(" ", "bad", null, true)))
                .expectError(ConstraintViolationException.class)
                .verify(Duration.ofSeconds(5));
        String role =
                database.sql("SELECT role FROM app_user LIMIT 1")
                        .map(row -> row.get("role", String.class))
                        .one()
                        .block();
        assertThat(role).isEqualTo("STUDENT");
    }

    @Test
    void referenceIsIdempotentAndGuardsDeleteAndRoleButAllowsDeactivation() {
        UserResponse user = create("s@example.org");
        for (int i = 0; i < 2; i++)
            web.put()
                    .uri("/internal/users/" + user.id() + "/reference?role=STUDENT")
                    .exchange()
                    .expectStatus()
                    .isOk();
        web.delete().uri("/api/v1/users/" + user.id()).exchange().expectStatus().isEqualTo(409);
        web.put()
                .uri("/api/v1/users/" + user.id())
                .bodyValue(body("s@example.org", UserRole.PROFESSOR, true))
                .exchange()
                .expectStatus()
                .isEqualTo(409);
        web.put()
                .uri("/api/v1/users/" + user.id())
                .bodyValue(body("s@example.org", UserRole.STUDENT, false))
                .exchange()
                .expectStatus()
                .isOk();
        web.put()
                .uri("/internal/users/" + user.id() + "/reference?role=STUDENT")
                .exchange()
                .expectStatus()
                .isEqualTo(409);
        web.put()
                .uri("/internal/users/999/reference?role=STUDENT")
                .exchange()
                .expectStatus()
                .isNotFound();
    }

    @Test
    void failedReferenceRollsBackAndDoesNotProtectUser() {
        UserResponse user = create("s@example.org");
        web.put()
                .uri("/internal/users/" + user.id() + "/reference?role=PROFESSOR")
                .exchange()
                .expectStatus()
                .isEqualTo(409);
        assertThat(repository.findById(user.id()).block().isReferenced()).isFalse();
        web.delete().uri("/api/v1/users/" + user.id()).exchange().expectStatus().isNoContent();
    }

    @Test
    void concurrentReferenceAndDeleteCannotLeaveADeletedReferencedUser() {
        long id = create("s@example.org").id();
        var results =
                Mono.zip(
                                service.reference(id, UserRole.STUDENT)
                                        .map(value -> true)
                                        .onErrorReturn(false),
                                service.delete(id).thenReturn(true).onErrorReturn(false))
                        .block(Duration.ofSeconds(10));
        assertThat(results.getT1() && results.getT2()).isFalse();
        if (results.getT1()) assertThat(repository.findById(id).block().isReferenced()).isTrue();
    }

    @Test
    void servesOpenApiAndHealthWithoutExposingInternalApi() {
        web.get()
                .uri("/v3/api-docs")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.servers[0].url")
                .isEqualTo("/")
                .jsonPath("$.paths['/api/v1/users']")
                .exists()
                .jsonPath("$.paths['/internal/users/{id}/reference']")
                .doesNotExist()
                .jsonPath("$.paths['/api/v1/users/{id}'].delete.responses['204'].content")
                .doesNotExist();
        web.get().uri("/actuator/health").exchange().expectStatus().isOk();
    }

    @Test
    void jwtLoginRolesAndPasswordSecrecy() {
        UserResponse student = create("login@example.org");
        String hash = repository.findById(student.id()).block().getPasswordHash();
        assertThat(hash).isNotEqualTo("TestPassword123!").startsWith("$2a$");
        assertThat(
                        new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder()
                                .matches("TestPassword123!", hash))
                .isTrue();
        var anonymous =
                web.mutate().defaultHeaders(headers -> headers.remove("Authorization")).build();
        anonymous.get().uri("/api/v1/users").exchange().expectStatus().isUnauthorized();
        anonymous
                .get()
                .uri("/api/v1/users")
                .header("Authorization", "Bearer broken")
                .exchange()
                .expectStatus()
                .isUnauthorized();
        anonymous
                .post()
                .uri("/api/v1/auth/login")
                .bodyValue(Map.of("email", student.email(), "password", "wrong"))
                .exchange()
                .expectStatus()
                .isUnauthorized();
        var login =
                anonymous
                        .post()
                        .uri("/api/v1/auth/login")
                        .bodyValue(Map.of("email", student.email(), "password", "TestPassword123!"))
                        .exchange()
                        .expectStatus()
                        .isOk()
                        .expectBody(ru.itmo.courses.user.auth.AuthController.TokenResponse.class)
                        .returnResult()
                        .getResponseBody();
        var studentWeb =
                anonymous
                        .mutate()
                        .defaultHeader("Authorization", "Bearer " + login.accessToken())
                        .build();
        studentWeb
                .get()
                .uri("/api/v1/users/" + student.id())
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.password")
                .doesNotExist()
                .jsonPath("$.passwordHash")
                .doesNotExist();
        studentWeb
                .post()
                .uri("/api/v1/users")
                .bodyValue(createBody("blocked@example.org", UserRole.SUPERVISOR, true))
                .exchange()
                .expectStatus()
                .isForbidden();
        studentWeb
                .put()
                .uri("/api/v1/users/" + student.id())
                .bodyValue(body(student.email(), UserRole.SUPERVISOR, true))
                .exchange()
                .expectStatus()
                .isForbidden();
        var adminWeb =
                anonymous
                        .mutate()
                        .defaultHeader(
                                "Authorization",
                                "Bearer "
                                        + ru.itmo.courses.common.security.JwtTokens.issue(
                                                jwtEncoder, student.id(), "ADMIN"))
                        .build();
        adminWeb.post()
                .uri("/api/v1/users")
                .bodyValue(createBody("admin-blocked@example.org", UserRole.STUDENT, true))
                .exchange()
                .expectStatus()
                .isForbidden();
        web.put()
                .uri("/api/v1/users/" + student.id())
                .bodyValue(body(student.email(), UserRole.STUDENT, false))
                .exchange()
                .expectStatus()
                .isOk();
        anonymous
                .post()
                .uri("/api/v1/auth/login")
                .bodyValue(Map.of("email", student.email(), "password", "TestPassword123!"))
                .exchange()
                .expectStatus()
                .isUnauthorized();
    }

    @Test
    void userAndContactEventShareReactiveTransaction() {
        var user = create("event@example.org");
        var payload =
                database.sql(
                                "SELECT payload FROM event_outbox WHERE payload LIKE"
                                        + " '%event@example.org%'")
                        .map(row -> row.get("payload", String.class))
                        .one()
                        .block();
        assertThat(payload).contains("USER_CHANGED").doesNotContain("password", "TestPassword123!");
        database.sql(
                        "CREATE FUNCTION reject_user_event() RETURNS trigger AS $$ BEGIN RAISE"
                                + " EXCEPTION 'outbox unavailable' USING ERRCODE='23514'; END; $$"
                                + " LANGUAGE plpgsql")
                .fetch()
                .rowsUpdated()
                .block();
        database.sql(
                        "CREATE TRIGGER reject_user_event BEFORE INSERT ON event_outbox FOR EACH"
                                + " ROW EXECUTE FUNCTION reject_user_event()")
                .fetch()
                .rowsUpdated()
                .block();
        try {
            web.post()
                    .uri("/api/v1/users")
                    .bodyValue(createBody("rollback@example.org", UserRole.STUDENT, true))
                    .exchange()
                    .expectStatus()
                    .isEqualTo(409);
            assertThat(repository.findByEmail("rollback@example.org").block()).isNull();
        } finally {
            database.sql("DROP TRIGGER reject_user_event ON event_outbox")
                    .fetch()
                    .rowsUpdated()
                    .block();
            database.sql("DROP FUNCTION reject_user_event()").fetch().rowsUpdated().block();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void reactiveOutboxRetriesFailedSendAndMarksOnlyAcknowledgedRows() {
        create("publish@example.org");
        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        when(kafka.getProducerFactory()).thenReturn(mock(ProducerFactory.class));
        var publisher = new ReactiveOutboxPublisher(database, transaction, kafka, eventJson);
        when(kafka.send(anyString(), anyString(), anyString()))
                .thenReturn(
                        CompletableFuture.failedFuture(new IllegalStateException("Kafka offline")));
        publisher.publish();
        Long pending =
                database.sql(
                                "SELECT count(*) AS total FROM event_outbox WHERE published_at IS"
                                    + " NULL")
                        .map(row -> row.get("total", Long.class))
                        .one()
                        .block();
        assertThat(pending).isEqualTo(1);
        when(kafka.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(null));
        publisher.publish();
        publisher.publish();
        Long sent =
                database.sql(
                                "SELECT count(*) AS total FROM event_outbox WHERE published_at IS"
                                    + " NOT NULL")
                        .map(row -> row.get("total", Long.class))
                        .one()
                        .block();
        assertThat(sent).isEqualTo(1);
        verify(kafka, times(2)).send(eq("user-events"), anyString(), anyString());
    }

    private UserResponse create(String email) {
        var result =
                web.post()
                        .uri("/api/v1/users")
                        .bodyValue(createBody(email, UserRole.STUDENT, true))
                        .exchange()
                        .expectStatus()
                        .isCreated()
                        .expectBody(UserResponse.class)
                        .returnResult();
        UserResponse user = result.getResponseBody();
        assertThat(user).isNotNull();
        assertThat(result.getResponseHeaders().getFirst("Location"))
                .isEqualTo("/api/v1/users/" + user.id());
        return user;
    }

    private Map<String, Object> createBody(String email, UserRole role, boolean active) {
        return Map.of(
                "fullName",
                "Student",
                "email",
                email,
                "role",
                role,
                "active",
                active,
                "password",
                "TestPassword123!");
    }

    private UserRequest body(String email, UserRole role, boolean active) {
        return new UserRequest(" Student ", email, role, active);
    }
}
