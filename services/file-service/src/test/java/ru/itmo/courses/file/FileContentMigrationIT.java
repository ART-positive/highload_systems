package ru.itmo.courses.file;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;

import ru.itmo.courses.common.exception.DependencyUnavailableException;
import ru.itmo.courses.file.adapter.S3FileContentStore;
import ru.itmo.courses.file.adapter.V2__MoveFileContentToS3;

import software.amazon.awssdk.services.s3.S3Client;

import java.util.UUID;

@Testcontainers
class FileContentMigrationIT {
    @Container static PostgreSQLContainer<?> db = new PostgreSQLContainer<>("postgres:17.9-alpine");
    @Container static GenericContainer<?> s3 = S3TestSupport.container();
    static final UUID FIRST = UUID.fromString("00000000-0000-0000-0000-000000000001");
    static final UUID SECOND = UUID.fromString("00000000-0000-0000-0000-000000000002");
    S3Client client;
    S3FileContentStore objects;
    JdbcTemplate jdbc;

    FluentConfiguration flyway() {
        return Flyway.configure()
                .dataSource(db.getJdbcUrl(), db.getUsername(), db.getPassword())
                .locations("classpath:db/migration")
                .cleanDisabled(false);
    }

    @BeforeEach
    void legacyDatabase() {
        client = S3TestSupport.client(s3);
        objects = new S3FileContentStore(client, S3TestSupport.BUCKET);
        objects.ensureBucket();
        for (var object :
                client.listObjectsV2(request -> request.bucket(S3TestSupport.BUCKET)).contents())
            client.deleteObject(request -> request.bucket(S3TestSupport.BUCKET).key(object.key()));
        flyway().load().clean();
        flyway().target("1").load().migrate();
        jdbc =
                new JdbcTemplate(
                        new DriverManagerDataSource(
                                db.getJdbcUrl(), db.getUsername(), db.getPassword()));
        for (var id : new UUID[] {FIRST, SECOND}) {
            jdbc.update(
                    "INSERT INTO stored_file(id,owner_id,filename,content_type,content,created_at)"
                        + " VALUES(?,7,'legacy.bin','application/octet-stream',?,now())",
                    id,
                    new byte[] {0, 1, (byte) 255});
        }
        jdbc.update(
                "INSERT INTO event_outbox(id,topic,payload) VALUES(?,'file-events','legacy event')",
                UUID.randomUUID());
    }

    @AfterEach
    void close() {
        client.close();
    }

    @Test
    void preservesLegacyBytesAndOutboxWhileRemovingBlobColumn() {
        flyway().javaMigrations(new V2__MoveFileContentToS3(objects)).load().migrate();
        for (var id : new UUID[] {FIRST, SECOND})
            assertThat(objects.read(id)).isEqualTo(new byte[] {0, 1, (byte) 255});
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stored_file WHERE size=3", Long.class))
                .isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM event_outbox", Long.class))
                .isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM information_schema.columns WHERE"
                                    + " table_name='stored_file' AND column_name='content'",
                                Long.class))
                .isZero();
    }

    @Test
    void failedTransferKeepsLegacyBytesAndCanBeRetried() {
        var failing = spy(objects);
        doThrow(new DependencyUnavailableException("S3 offline", null))
                .when(failing)
                .save(eq(SECOND), any(byte[].class));
        assertThatThrownBy(
                        () ->
                                flyway().javaMigrations(new V2__MoveFileContentToS3(failing))
                                        .load()
                                        .migrate())
                .hasRootCauseMessage("S3 offline");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM stored_file WHERE octet_length(content)=3",
                                Long.class))
                .isEqualTo(2);
        flyway().javaMigrations(new V2__MoveFileContentToS3(objects)).load().migrate();
        assertThat(objects.read(SECOND)).isEqualTo(new byte[] {0, 1, (byte) 255});
        assertThat(client.listObjectsV2(request -> request.bucket(S3TestSupport.BUCKET)).contents())
                .hasSize(2);
    }
}
