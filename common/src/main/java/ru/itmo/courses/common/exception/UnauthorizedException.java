package ru.itmo.courses.common.exception;

public class UnauthorizedException extends RuntimeException {
    public UnauthorizedException() {
        super("Неверный email или пароль");
    }
}
