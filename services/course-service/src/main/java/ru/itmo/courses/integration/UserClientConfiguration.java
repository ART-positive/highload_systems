package ru.itmo.courses.integration;

import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import feign.codec.ErrorDecoder;
import feign.RequestInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.util.Assert;
import ru.itmo.courses.common.exception.ConflictException;
import ru.itmo.courses.common.exception.NotFoundException;

public class UserClientConfiguration {
    @Bean
    RequestInterceptor gatewayCredentials(@Value("${app.gateway.client-token}") String token) {
        Assert.isTrue(token.length() >= 32 && !token.isBlank(), "Gateway client token must contain at least 32 characters");
        return template -> {
            template.header("X-Service-Token", token);
            var authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication instanceof JwtAuthenticationToken jwt) {
                template.header("Authorization", "Bearer " + jwt.getToken().getTokenValue());
            }
        };
    }

    @Bean
    ErrorDecoder userErrorDecoder() {
        return (method, response) -> switch (response.status()) {
            case 404 -> new NotFoundException("Пользователь не найден");
            case 409 -> new ConflictException("Пользователь неактивен или его роль не подходит для операции");
            default -> new ErrorDecoder.Default().decode(method, response);
        };
    }
}
