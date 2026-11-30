package ru.itmo.courses.file.domain;

import java.time.Instant;
import java.util.UUID;

public record FileMetadata(
        UUID id, long ownerId, String filename, String contentType, int size, Instant createdAt) {}
