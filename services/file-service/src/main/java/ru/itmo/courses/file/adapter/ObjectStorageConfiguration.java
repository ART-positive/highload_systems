package ru.itmo.courses.file.adapter;

import org.flywaydb.core.api.migration.JavaMigration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import ru.itmo.courses.file.application.FileContentStore;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

import java.net.URI;
import java.time.Duration;

@Configuration
public class ObjectStorageConfiguration {
    @Bean(destroyMethod = "close")
    S3Client s3Client(
            @Value("${app.s3.endpoint:}") String endpoint,
            @Value("${app.s3.region:us-east-1}") String region,
            @Value("${app.s3.access-key:}") String access,
            @Value("${app.s3.secret-key:}") String secret) {
        if (access.isBlank() != secret.isBlank())
            throw new IllegalArgumentException("Задайте оба ключа S3 или используйте IAM");
        var builder =
                S3Client.builder()
                        .region(Region.of(region))
                        .httpClientBuilder(
                                UrlConnectionHttpClient.builder()
                                        .connectionTimeout(Duration.ofSeconds(5))
                                        .socketTimeout(Duration.ofSeconds(15)))
                        .overrideConfiguration(
                                config ->
                                        config.apiCallTimeout(Duration.ofSeconds(30))
                                                .apiCallAttemptTimeout(Duration.ofSeconds(15)))
                        .credentialsProvider(
                                access.isBlank()
                                        ? DefaultCredentialsProvider.create()
                                        : StaticCredentialsProvider.create(
                                                AwsBasicCredentials.create(access, secret)));
        if (!endpoint.isBlank())
            builder.endpointOverride(URI.create(endpoint)).forcePathStyle(true);
        return builder.build();
    }

    @Bean
    S3FileContentStore s3Objects(
            S3Client client,
            @Value("${app.s3.bucket}") String bucket,
            @Value("${app.s3.create-bucket:false}") boolean createBucket) {
        var objects = new S3FileContentStore(client, bucket);
        if (createBucket) objects.ensureBucket();
        return objects;
    }

    @Bean
    JavaMigration migrateFileContent(S3FileContentStore objects) {
        return new V2__MoveFileContentToS3(objects);
    }

    @Bean
    ObjectDeletionQueue objectDeletionQueue(
            JdbcTemplate jdbc, S3FileContentStore objects, PlatformTransactionManager tx) {
        return new ObjectDeletionQueue(jdbc, objects, tx);
    }

    @Bean
    @Primary
    FileContentStore fileContentStore(S3FileContentStore objects, ObjectDeletionQueue deletion) {
        return new TransactionalFileContentStore(objects, deletion);
    }
}
