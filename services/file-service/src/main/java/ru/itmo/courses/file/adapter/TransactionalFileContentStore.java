package ru.itmo.courses.file.adapter;

import lombok.RequiredArgsConstructor;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import ru.itmo.courses.file.application.FileContentStore;

import java.util.UUID;

@RequiredArgsConstructor
public class TransactionalFileContentStore implements FileContentStore {
    private final S3FileContentStore objects;
    private final ObjectDeletionQueue deletion;

    @Override
    public void save(UUID id, byte[] bytes) {
        requireTransaction();
        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCompletion(int status) {
                        if (status == STATUS_ROLLED_BACK) deletion.compensate(id);
                    }
                });
        objects.save(id, bytes);
    }

    @Override
    public byte[] read(UUID id) {
        return objects.read(id);
    }

    @Override
    public void delete(UUID id) {
        requireTransaction();
        deletion.enqueue(id);
    }

    private void requireTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Изменение файлов требует транзакцию");
    }
}
