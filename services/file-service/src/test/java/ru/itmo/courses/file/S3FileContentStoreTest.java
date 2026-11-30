package ru.itmo.courses.file;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;

import ru.itmo.courses.common.exception.DependencyUnavailableException;
import ru.itmo.courses.file.adapter.S3FileContentStore;

import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.util.List;
import java.util.UUID;

class S3FileContentStoreTest {
    @Test
    void mapsConnectionFailureToDependencyUnavailable() {
        assertUnavailable(SdkClientException.create("Connection refused"));
    }

    @Test
    void mapsStorageFailureToDependencyUnavailable() {
        assertUnavailable(S3Exception.builder().statusCode(503).message("Storage offline").build());
    }

    private void assertUnavailable(SdkException failure) {
        var client =
                mock(
                        S3Client.class,
                        invocation -> {
                            throw failure;
                        });
        var objects = new S3FileContentStore(client, "test-bucket");
        var id = UUID.randomUUID();
        for (Runnable operation :
                List.<Runnable>of(
                        () -> objects.save(id, new byte[] {1}),
                        () -> objects.read(id),
                        () -> objects.delete(id),
                        objects::ensureBucket)) {
            assertThatThrownBy(operation::run)
                    .isInstanceOf(DependencyUnavailableException.class)
                    .hasMessage("Хранилище файлов S3 недоступно")
                    .hasCause(failure);
        }
    }
}
