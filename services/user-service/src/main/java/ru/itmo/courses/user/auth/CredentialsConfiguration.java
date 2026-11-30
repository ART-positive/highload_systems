package ru.itmo.courses.user.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.*;

import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import ru.itmo.courses.user.model.*;
import ru.itmo.courses.user.repository.UserRepository;

import java.time.Duration;
import java.util.Locale;

@Configuration
public class CredentialsConfiguration {
    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(10);
    }

    @Bean
    @ConditionalOnProperty(
            name = "app.bootstrap.enabled",
            havingValue = "true",
            matchIfMissing = true)
    ApplicationRunner supervisor(
            UserRepository users,
            PasswordEncoder encoder,
            ru.itmo.courses.user.application.UserEvents events,
            org.springframework.transaction.reactive.TransactionalOperator transaction,
            @Value("${BOOTSTRAP_EMAIL:supervisor@example.org}") String email,
            @Value("${BOOTSTRAP_PASSWORD}") String password) {
        return args ->
                users.existsByRole(UserRole.SUPERVISOR)
                        .flatMap(
                                exists -> {
                                    if (exists) return Mono.empty();
                                    if (password.length() < 10 || password.length() > 72)
                                        throw new IllegalArgumentException(
                                                "Bootstrap password must contain 10..72"
                                                        + " characters");
                                    return Mono.fromCallable(() -> encoder.encode(password))
                                            .subscribeOn(Schedulers.boundedElastic())
                                            .flatMap(
                                                    hash -> {
                                                        var user =
                                                                new AppUser(
                                                                        "Supervisor",
                                                                        email.strip()
                                                                                .toLowerCase(
                                                                                        Locale
                                                                                                .ROOT),
                                                                        UserRole.SUPERVISOR,
                                                                        true);
                                                        user.setPasswordHash(hash);
                                                        return users.save(user)
                                                                .flatMap(
                                                                        saved ->
                                                                                events.changed(
                                                                                                saved)
                                                                                        .thenReturn(
                                                                                                saved));
                                                    })
                                            .then();
                                })
                        .as(transaction::transactional)
                        .block(Duration.ofSeconds(30));
    }
}
