package ru.itmo.courses.user.application;

import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import ru.itmo.courses.user.repository.UserRepository;

import java.util.Locale;

public class LoginService {
    private final UserRepository users;
    private final PasswordHash hash;
    private final TokenIssuer tokens;

    public LoginService(UserRepository users, PasswordHash hash, TokenIssuer tokens) {
        this.users = users;
        this.hash = hash;
        this.tokens = tokens;
    }

    public Mono<String> login(String email, String password) {
        return users.findByEmail(email.strip().toLowerCase(Locale.ROOT))
                .filter(user -> user.isActive() && user.getPasswordHash() != null)
                .flatMap(
                        user ->
                                Mono.fromCallable(
                                                () ->
                                                        hash.matches(
                                                                password, user.getPasswordHash()))
                                        .subscribeOn(Schedulers.boundedElastic())
                                        .filter(Boolean::booleanValue)
                                        .map(
                                                ok ->
                                                        tokens.issue(
                                                                user.getId(),
                                                                user.getRole().name())))
                .switchIfEmpty(
                        Mono.error(new ru.itmo.courses.common.exception.UnauthorizedException()));
    }
}
