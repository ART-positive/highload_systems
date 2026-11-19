package ru.itmo.courses.file;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

import java.net.URI;
import java.time.Duration;

final class S3TestSupport {
    static final String ACCESS = "storage_test";
    static final String SECRET = "test-storage-secret";
    static final String BUCKET = "course-files-test";

    static GenericContainer<?> container() {
        return new GenericContainer<>(
                        DockerImageName.parse(
                                "course-management-minio:RELEASE.2025-10-15T17-29-55Z"))
                .withEnv("MINIO_ROOT_USER", ACCESS)
                .withEnv("MINIO_ROOT_PASSWORD", SECRET)
                .withExposedPorts(9000)
                .waitingFor(Wait.forHttp("/minio/health/live").forPort(9000))
                .withStartupTimeout(Duration.ofSeconds(120));
    }

    static String endpoint(GenericContainer<?> container) {
        return "http://" + container.getHost() + ":" + container.getMappedPort(9000);
    }

    static S3Client client(GenericContainer<?> container) {
        return S3Client.builder()
                .endpointOverride(URI.create(endpoint(container)))
                .region(Region.US_EAST_1)
                .forcePathStyle(true)
                .credentialsProvider(
                        StaticCredentialsProvider.create(
                                AwsBasicCredentials.create(ACCESS, SECRET)))
                .httpClientBuilder(UrlConnectionHttpClient.builder())
                .build();
    }

    private S3TestSupport() {}
}
