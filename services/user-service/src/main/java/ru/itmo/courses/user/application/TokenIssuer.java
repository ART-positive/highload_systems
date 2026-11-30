package ru.itmo.courses.user.application;

public interface TokenIssuer {
    String issue(long id, String role);
}
