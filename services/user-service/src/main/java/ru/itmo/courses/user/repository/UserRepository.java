package ru.itmo.courses.user.repository;

import reactor.core.publisher.*;

import ru.itmo.courses.common.application.PageQuery;
import ru.itmo.courses.user.model.AppUser;
import ru.itmo.courses.user.model.UserRole;

public interface UserRepository {
    Mono<AppUser> findById(Long id);

    Mono<AppUser> findByEmail(String email);

    Mono<Boolean> existsByRole(UserRole role);

    Flux<AppUser> findAllBy(PageQuery pageable);

    Mono<AppUser> findLockedById(long id);

    Mono<AppUser> save(AppUser user);

    Mono<Void> delete(AppUser user);

    Mono<Long> count();
}
