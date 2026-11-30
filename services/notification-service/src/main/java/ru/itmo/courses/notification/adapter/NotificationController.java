package ru.itmo.courses.notification.adapter;

import lombok.RequiredArgsConstructor;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import ru.itmo.courses.notification.application.NotificationService;
import ru.itmo.courses.notification.domain.Notification;

import java.util.*;

@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
public class NotificationController {
    private final NotificationService service;

    @GetMapping
    public Mono<List<Notification>> list(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return Mono.fromCallable(() -> service.list(Long.parseLong(jwt.getSubject()), page, size))
                .subscribeOn(Schedulers.boundedElastic());
    }

    @PatchMapping("/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> read(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return Mono.fromRunnable(() -> service.markRead(id, Long.parseLong(jwt.getSubject())))
                .subscribeOn(Schedulers.boundedElastic())
                .then();
    }
}
