package ru.itmo.courses.user.application;

public interface PasswordHash {
    String encode(String password);

    boolean matches(String password, String hash);
}
