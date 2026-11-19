package ru.itmo.courses.file;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.util.LinkedMultiValueMap;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;

import ru.itmo.courses.common.exception.DependencyUnavailableException;
import ru.itmo.courses.common.security.JwtTokens;
import ru.itmo.courses.file.adapter.ObjectDeletionQueue;
import ru.itmo.courses.file.adapter.S3FileContentStore;
import ru.itmo.courses.file.domain.FileMetadata;

import software.amazon.awssdk.services.s3.S3Client;

import java.util.*;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "spring.config.location=file:../../config-repo/application.yml,file:../../config-repo/file-service.yml",
            "spring.cloud.config.enabled=false",
            "eureka.client.enabled=false",
            "server.port=0",
            "app.file-cleanup.initial-delay=3600000",
            "app.gateway.token=test-file-gateway-secret-at-least-32-chars",
            "app.jwt.secret=test-jwt-signing-secret-at-least-32-chars"
        })
@AutoConfigureWebTestClient
@Testcontainers
class FileServiceIT {
    @Container static PostgreSQLContainer<?> db = new PostgreSQLContainer<>("postgres:17.9-alpine");
    @Container static GenericContainer<?> s3 = S3TestSupport.container();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", db::getJdbcUrl);
        r.add("spring.datasource.username", db::getUsername);
        r.add("spring.datasource.password", db::getPassword);
        r.add("app.s3.endpoint", () -> S3TestSupport.endpoint(s3));
        r.add("app.s3.access-key", () -> S3TestSupport.ACCESS);
        r.add("app.s3.secret-key", () -> S3TestSupport.SECRET);
        r.add("app.s3.bucket", () -> S3TestSupport.BUCKET);
    }

    @Autowired WebTestClient web;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtEncoder encoder;
    @Autowired S3Client client;
    @Autowired ObjectDeletionQueue deletion;
    @MockitoSpyBean S3FileContentStore objects;

    WebTestClient user(long id) {
        return web.mutate()
                .defaultHeader("X-Gateway-Token", "test-file-gateway-secret-at-least-32-chars")
                .defaultHeader("Authorization", "Bearer " + JwtTokens.issue(encoder, id, "STUDENT"))
                .build();
    }

    @BeforeEach
    void clear() {
        reset(objects);
        jdbc.execute("TRUNCATE stored_file,event_outbox,file_object_deletion");
        for (var object :
                client.listObjectsV2(request -> request.bucket(S3TestSupport.BUCKET)).contents()) {
            client.deleteObject(request -> request.bucket(S3TestSupport.BUCKET).key(object.key()));
        }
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
        assertThat(
                        client.getObjectAsBytes(
                                        request ->
                                                request.bucket(S3TestSupport.BUCKET)
                                                        .key(S3FileContentStore.key(file.id())))
                                .asByteArray())
                .isEqualTo(bytes);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM information_schema.columns WHERE"
                                    + " table_schema='public' AND table_name='stored_file' AND"
                                    + " column_name='content'",
                                Long.class))
                .isZero();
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
        deletion.process();
        assertThat(client.listObjectsV2(request -> request.bucket(S3TestSupport.BUCKET)).contents())
                .isEmpty();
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
            assertThat(
                            client.listObjectsV2(request -> request.bucket(S3TestSupport.BUCKET))
                                    .contents())
                    .isEmpty();
        } finally {
            jdbc.execute("DROP TRIGGER reject_event ON event_outbox");
            jdbc.execute("DROP FUNCTION reject_event()");
        }
    }

    @Test
    void unavailableS3DoesNotCreateMetadataOrEvent() {
        doThrow(new DependencyUnavailableException("S3 offline", null))
                .when(objects)
                .save(any(UUID.class), any(byte[].class));
        upload(1, "offline.txt", new byte[] {1}, 503);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stored_file", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM event_outbox", Long.class)).isZero();
    }

    @Test
    void failedObjectDeleteIsRetriedWithoutRestoringMetadata() {
        var file = upload(1, "delete.txt", new byte[] {1, 2, 3}, 201);
        doThrow(new DependencyUnavailableException("S3 offline", null))
                .doCallRealMethod()
                .when(objects)
                .delete(file.id());
        user(1).delete().uri("/api/v1/files/" + file.id()).exchange().expectStatus().isNoContent();
        deletion.process();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM file_object_deletion", Long.class))
                .isEqualTo(1);
        user(1).get().uri("/api/v1/files/" + file.id()).exchange().expectStatus().isNotFound();
        deletion.process();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM file_object_deletion", Long.class))
                .isZero();
        assertThat(client.listObjectsV2(request -> request.bucket(S3TestSupport.BUCKET)).contents())
                .isEmpty();
    }

    @Test
    void rollbackCleanupFailureIsPersistedForRetry() {
        doThrow(new DependencyUnavailableException("S3 offline", null))
                .doCallRealMethod()
                .when(objects)
                .delete(any(UUID.class));
        jdbc.execute(
                "CREATE FUNCTION reject_event() RETURNS trigger AS $$ BEGIN RAISE EXCEPTION 'test"
                    + " rollback'; END; $$ LANGUAGE plpgsql");
        jdbc.execute(
                "CREATE TRIGGER reject_event BEFORE INSERT ON event_outbox FOR EACH ROW EXECUTE"
                    + " FUNCTION reject_event()");
        try {
            upload(1, "retry-rollback.txt", new byte[] {9}, 500);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM stored_file", Long.class))
                    .isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM file_object_deletion", Long.class))
                    .isEqualTo(1);
            deletion.process();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM file_object_deletion", Long.class))
                    .isZero();
            assertThat(
                            client.listObjectsV2(request -> request.bucket(S3TestSupport.BUCKET))
                                    .contents())
                    .isEmpty();
        } finally {
            jdbc.execute("DROP TRIGGER reject_event ON event_outbox");
            jdbc.execute("DROP FUNCTION reject_event()");
        }
    }
}
