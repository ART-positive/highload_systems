package ru.itmo.courses.user.adapter;

import static ru.itmo.courses.common.security.UseCaseTransactions.wrap;

import org.springframework.context.annotation.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;

import ru.itmo.courses.user.application.*;
import ru.itmo.courses.user.repository.UserRepository;
import ru.itmo.courses.user.service.UserService;

@Configuration
public class UserUseCases {
    @Bean
    PasswordHash passwordHash(PasswordEncoder encoder) {
        return new PasswordHash() {
            public String encode(String password) {
                return encoder.encode(password);
            }

            public boolean matches(String password, String hash) {
                return encoder.matches(password, hash);
            }
        };
    }

    @Bean
    TokenIssuer tokenIssuer(org.springframework.security.oauth2.jwt.JwtEncoder encoder) {
        return (id, role) -> ru.itmo.courses.common.security.JwtTokens.issue(encoder, id, role);
    }

    @Bean
    LoginService loginService(UserRepository users, PasswordHash hash, TokenIssuer issuer) {
        return new LoginService(users, hash, issuer);
    }

    @Bean
    UserService users(
            UserRepository users,
            PasswordHash hash,
            UserEvents events,
            ReactiveTransactionManager tx) {
        return wrap(
                new UserService(users, hash, events),
                tx,
                "create",
                "update",
                "changePassword",
                "delete",
                "reference");
    }

    @Bean
    TransactionalOperator reactiveTransaction(ReactiveTransactionManager tx) {
        return TransactionalOperator.create(tx);
    }
}
