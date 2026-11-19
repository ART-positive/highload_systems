package ru.itmo.courses.file.adapter;

import lombok.extern.slf4j.Slf4j;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

@Slf4j
public class ObjectDeletionQueue {
    private final JdbcTemplate jdbc;
    private final S3FileContentStore objects;
    private final TransactionTemplate transaction;
    private final TransactionTemplate independent;

    public ObjectDeletionQueue(
            JdbcTemplate jdbc, S3FileContentStore objects, PlatformTransactionManager manager) {
        this.jdbc = jdbc;
        this.objects = objects;
        transaction = new TransactionTemplate(manager);
        independent = new TransactionTemplate(manager);
        independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public void enqueue(UUID id) {
        jdbc.update(
                "INSERT INTO file_object_deletion(file_id) VALUES(?) ON CONFLICT DO NOTHING", id);
    }

    public void compensate(UUID id) {
        try {
            objects.delete(id);
        } catch (Exception ex) {
            log.warn("Удаление объекта после отката отложено: {}", ex.getMessage(), ex);
            try {
                independent.executeWithoutResult(status -> enqueue(id));
            } catch (Exception queueError) {
                log.error(
                        "Не удалось сохранить задание удаления S3: {}",
                        queueError.getMessage(),
                        queueError);
            }
        }
    }

    @Scheduled(
            initialDelayString = "${app.file-cleanup.initial-delay:2000}",
            fixedDelayString = "${app.file-cleanup.delay:2000}")
    public void process() {
        transaction.executeWithoutResult(
                status -> {
                    var ids =
                            jdbc.query(
                                    "SELECT file_id FROM file_object_deletion ORDER BY"
                                        + " created_at,file_id LIMIT 20 FOR UPDATE SKIP LOCKED",
                                    (row, i) -> row.getObject("file_id", UUID.class));
                    for (var id : ids) {
                        try {
                            objects.delete(id);
                            jdbc.update("DELETE FROM file_object_deletion WHERE file_id=?", id);
                        } catch (Exception ex) {
                            log.warn("Удаление объекта S3 отложено: {}", ex.getMessage(), ex);
                            break;
                        }
                    }
                });
    }
}
