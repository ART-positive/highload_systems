package ru.itmo.courses.file.application;

import ru.itmo.courses.common.exception.NotFoundException;
import ru.itmo.courses.events.application.EventOutbox;
import ru.itmo.courses.events.domain.IntegrationEvent;
import ru.itmo.courses.file.domain.*;

import java.time.Instant;
import java.util.*;

public class FileService {
    public static final int MAX_SIZE = 5 * 1024 * 1024;
    private final FileStore store;
    private final EventOutbox events;

    public FileService(FileStore store, EventOutbox events) {
        this.store = store;
        this.events = events;
    }

    public FileMetadata upload(long ownerId, String filename, byte[] bytes) {
        if (bytes.length == 0 || bytes.length > MAX_SIZE)
            throw new IllegalArgumentException("Файл должен занимать от 1 байта до 5 МиБ");
        String safe = filename.replace('\\', '/');
        safe = safe.substring(safe.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}]", "_");
        if (safe.isBlank() || safe.length() > 255)
            throw new IllegalArgumentException("Некорректное имя файла");
        var metadata =
                new FileMetadata(
                        UUID.randomUUID(),
                        ownerId,
                        safe,
                        "application/octet-stream",
                        bytes.length,
                        Instant.now());
        store.save(new StoredFile(metadata, bytes));
        events.append(
                "file-events",
                IntegrationEvent.create("FILE_UPLOADED", ownerId, null, "Загружен файл: " + safe));
        return metadata;
    }

    public StoredFile download(UUID id, long ownerId) {
        return store.find(id)
                .filter(f -> f.metadata().ownerId() == ownerId)
                .orElseThrow(() -> new NotFoundException("Файл не найден"));
    }

    public List<FileMetadata> list(long ownerId, int page, int size) {
        if (page < 0 || size < 1 || size > 50)
            throw new IllegalArgumentException("Размер страницы от 1 до 50");
        return store.list(ownerId, Math.multiplyExact((long) page, size), size);
    }

    public void delete(UUID id, long ownerId) {
        if (!store.delete(id, ownerId)) throw new NotFoundException("Файл не найден");
    }
}
