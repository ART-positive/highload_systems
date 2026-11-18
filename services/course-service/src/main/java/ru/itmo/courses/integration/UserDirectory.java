package ru.itmo.courses.integration;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestParam;

import ru.itmo.courses.user.dto.UserResponse;
import ru.itmo.courses.user.model.UserRole;

@FeignClient(
        name = "api-gateway",
        contextId = "userDirectory",
        configuration = UserClientConfiguration.class,
        fallbackFactory = UserDirectoryFallback.class)
public interface UserDirectory extends ru.itmo.courses.course.application.UserDirectoryPort {
    @GetMapping("/api/v1/users/{id}")
    UserResponse getUser(@PathVariable("id") long id);

    @PutMapping("/internal/users/{id}/reference")
    UserResponse requireActive(@PathVariable("id") long id, @RequestParam("role") UserRole role);
}
