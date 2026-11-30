package ru.itmo.courses.common.application;

public interface Actor {
    long id();

    boolean hasRole(String role);

    void owner(long ownerId);
}
