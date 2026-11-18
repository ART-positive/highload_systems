package ru.itmo.courses.file.domain;

public record StoredFile(FileMetadata metadata, byte[] content) {}
