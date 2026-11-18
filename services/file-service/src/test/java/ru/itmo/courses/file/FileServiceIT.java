package ru.itmo.courses.file;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.test.context.*;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.util.LinkedMultiValueMap;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;

import ru.itmo.courses.common.security.JwtTokens;
import ru.itmo.courses.file.domain.FileMetadata;

import java.util.*;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "spring.config.location=file:../../config-repo/application.yml,file:../../config-repo/file-service.yml",
            "spring.cloud.config.enabled=false",
            "eureka.client.enabled=false",
            "server.port=0",
            "app.gateway.token=test-file-gateway-secret-at-least-32-chars",
            "app.jwt.secret=test-jwt-signing-secret-at-least-32-chars"
        })
@AutoConfigureWebTestClient
@Testcontainers
class FileServiceIT {
    @Container static PostgreSQLContainer<?> db = new PostgreSQLContainer<>("postgres:17.9-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", db::getJdbcUrl);
        r.add("spring.datasource.username", db::getUsername);
        r.add("spring.datasource.password", db::getPassword);
    }

    @Autowired WebTestClient web;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtEncoder encoder;

    WebTestClient user(long id) {
        return web.mutate()
                .defaultHeader("X-Gateway-Token", "test-file-gateway-secret-at-least-32-chars")
                .defaultHeader("Authorization", "Bearer " + JwtTokens.issue(encoder, id, "STUDENT"))
                .build();
    }

    @BeforeEach
    void clear() {
        jdbc.execute("TRUNCATE stored_file,event_outbox");
    }

    FileMetadata upload(long user, String name, byte[] bytes, int expected) {
        var body = new LinkedMultiValueMap<String, Object>();
        body.add(
                "file",
                new ByteArrayResource(bytes) {
                    @Override
                    public String getFilename() {
                        return name;
                    }
                });
        var response =
                user(user)
                        .post()
                        .uri("/api/v1/files")
                        .contentType(org.springframework.http.MediaType.MULTIPART_FORM_DATA)
                        .bodyValue(body)
                        .exchange()
                        .expectStatus()
                        .isEqualTo(expected);
        return expected == 201
                ? response.expectBody(FileMetadata.class).returnResult().getResponseBody()
                : null;
    }

    @Test
    void uploadDownloadIsolationDeleteAndOutbox() {
        byte[] bytes = "Java course material".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var file = upload(1, "lesson.txt", bytes, 201);
        assertThat(file.filename()).isEqualTo("lesson.txt");
        user(1).get()
                .uri("/api/v1/files/" + file.id())
                .exchange()
                .expectStatus()
                .isOk()
                .expectHeader()
                .valueMatches("Content-Disposition", "attachment.*")
                .expectBody()
                .consumeWith(result -> assertThat(result.getResponseBody()).isEqualTo(bytes));
        user(2).get().uri("/api/v1/files/" + file.id()).exchange().expectStatus().isNotFound();
        user(2).delete().uri("/api/v1/files/" + file.id()).exchange().expectStatus().isNotFound();
        user(1).get()
                .uri("/api/v1/files")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.length()")
                .isEqualTo(1);
        user(2).get().uri("/api/v1/files").exchange().expectBody().json("[]");
        user(1).get().uri("/api/v1/files?size=51").exchange().expectStatus().isBadRequest();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM event_outbox WHERE published_at IS NULL",
                                Long.class))
                .isEqualTo(1);
        user(1).delete().uri("/api/v1/files/" + file.id()).exchange().expectStatus().isNoContent();
        user(1).get().uri("/api/v1/files/" + file.id()).exchange().expectStatus().isNotFound();
    }

    @Test
    void rejectsEmptyOversizedAndUnauthorized() {
        upload(1, "empty", new byte[0], 400);
        upload(1, "large", new byte[5 * 1024 * 1024 + 1], 413);
        web.get().uri("/api/v1/files").exchange().expectStatus().isForbidden();
        web.mutate()
                .defaultHeader("X-Gateway-Token", "test-file-gateway-secret-at-least-32-chars")
                .build()
                .get()
                .uri("/api/v1/files")
                .exchange()
                .expectStatus()
                .isUnauthorized();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stored_file", Long.class)).isZero();
    }

    @Test
    void failedOutboxInsertRollsBackFile() {
        jdbc.execute(
                "CREATE FUNCTION reject_event() RETURNS trigger AS $$ BEGIN RAISE EXCEPTION 'test"
                        + " rollback'; END; $$ LANGUAGE plpgsql");
        jdbc.execute(
                "CREATE TRIGGER reject_event BEFORE INSERT ON event_outbox FOR EACH ROW EXECUTE"
                        + " FUNCTION reject_event()");
        try {
            upload(1, "rollback.txt", new byte[] {1}, 500);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM stored_file", Long.class))
                    .isZero();
        } finally {
            jdbc.execute("DROP TRIGGER reject_event ON event_outbox");
            jdbc.execute("DROP FUNCTION reject_event()");
        }
    }
}
