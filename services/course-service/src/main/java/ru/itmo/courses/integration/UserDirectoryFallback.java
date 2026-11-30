package ru.itmo.courses.integration;

import org.springframework.cloud.openfeign.FallbackFactory;
import org.springframework.stereotype.Component;
import lombok.extern.slf4j.Slf4j;
import ru.itmo.courses.common.exception.ConflictException;
import ru.itmo.courses.common.exception.DependencyUnavailableException;
import ru.itmo.courses.common.exception.NotFoundException;
import ru.itmo.courses.user.dto.UserResponse;
import ru.itmo.courses.user.model.UserRole;

@Component
@Slf4j
public class UserDirectoryFallback implements FallbackFactory<UserDirectory> {
    @Override
    public UserDirectory create(Throwable cause) {
        log.debug("Feign-вызов сервиса пользователей завершился ошибкой", cause);
        return new UserDirectory() {
            @Override
            public UserResponse getUser(long id) {
                throw failure(cause);
            }

            @Override
            public UserResponse requireActive(long id, UserRole role) {
                throw failure(cause);
            }
        };
    }

    private RuntimeException failure(Throwable cause) {
        if (cause instanceof NotFoundException missing) {
            return missing;
        }
        if (cause instanceof ConflictException conflict) {
            return conflict;
        }
        if (cause instanceof feign.FeignException response) {
            log.warn("User Service request failed with HTTP {}", response.status());
        } else if (!(cause instanceof io.github.resilience4j.circuitbreaker.CallNotPermittedException)) {
            log.warn("User Service request failed: {}", cause.toString());
        }
        return new DependencyUnavailableException("Сервис пользователей временно недоступен. Повторите запрос позже", cause);
    }
}
