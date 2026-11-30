package ru.itmo.courses.file.application;

import java.util.UUID;

public interface FileContentStore {
    void save(UUID id, byte[] bytes);

    byte[] read(UUID id);

    void delete(UUID id);
}
