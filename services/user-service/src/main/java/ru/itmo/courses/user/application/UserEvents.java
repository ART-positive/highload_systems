package ru.itmo.courses.user.application;

import reactor.core.publisher.Mono;

import ru.itmo.courses.user.model.AppUser;

public interface UserEvents {
    Mono<Void> changed(AppUser user);
}
