package ru.itmo.courses.file.adapter;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import ru.itmo.courses.common.exception.DependencyUnavailableException;
import ru.itmo.courses.file.application.FileContentStore;

import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.util.UUID;

@RequiredArgsConstructor
@Slf4j
public class S3FileContentStore implements FileContentStore {
    private final S3Client client;
    private final String bucket;

    public static String key(UUID id) {
        return "files/" + id;
    }

    public void ensureBucket() {
        try {
            client.headBucket(request -> request.bucket(bucket));
        } catch (S3Exception ex) {
            if (ex.statusCode() != 404) throw unavailable(ex);
            try {
                client.createBucket(
                        request -> {
                            request.bucket(bucket);
                            String region = client.serviceClientConfiguration().region().id();
                            if (!region.equals("us-east-1"))
                                request.createBucketConfiguration(
                                        config -> config.locationConstraint(region));
                        });
            } catch (S3Exception createError) {
                if (createError.statusCode() != 409) throw unavailable(createError);
            } catch (SdkException createError) {
                throw unavailable(createError);
            }
        } catch (SdkException ex) {
            throw unavailable(ex);
        }
    }

    @Override
    public void save(UUID id, byte[] bytes) {
        try {
            client.putObject(
                    request ->
                            request.bucket(bucket)
                                    .key(key(id))
                                    .contentType("application/octet-stream"),
                    RequestBody.fromBytes(bytes));
        } catch (SdkException ex) {
            throw unavailable(ex);
        }
    }

    @Override
    public byte[] read(UUID id) {
        try {
            return client.getObjectAsBytes(request -> request.bucket(bucket).key(key(id)))
                    .asByteArray();
        } catch (SdkException ex) {
            throw unavailable(ex);
        }
    }

    @Override
    public void delete(UUID id) {
        try {
            client.deleteObject(request -> request.bucket(bucket).key(key(id)));
        } catch (SdkException ex) {
            throw unavailable(ex);
        }
    }

    private DependencyUnavailableException unavailable(SdkException ex) {
        log.warn("Ошибка S3: {}", ex.getMessage(), ex);
        return new DependencyUnavailableException("Хранилище файлов S3 недоступно", ex);
    }
}
