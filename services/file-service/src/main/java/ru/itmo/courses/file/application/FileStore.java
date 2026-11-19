package ru.itmo.courses.file.application;

import ru.itmo.courses.file.domain.*;

import java.util.*;

public interface FileStore {
    void save(FileMetadata file);

    Optional<FileMetadata> find(UUID id);

    List<FileMetadata> list(long ownerId, long offset, int size);

    boolean delete(UUID id, long ownerId);
}
