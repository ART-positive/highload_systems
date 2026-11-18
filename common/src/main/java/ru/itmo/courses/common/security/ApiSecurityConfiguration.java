package ru.itmo.courses.common.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtAuthenticationConverterAdapter;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;

@Configuration
public class ApiSecurityConfiguration {
    @Bean
    SecurityWebFilterChain apiSecurity(ServerHttpSecurity http) {
        var authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName("roles");
        authorities.setAuthorityPrefix("ROLE_");
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authorities);
        return http.csrf(ServerHttpSecurity.CsrfSpec::disable)
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
                .authorizeExchange(
                        auth ->
                                auth.pathMatchers(
                                                "/api/v1/auth/login",
                                                "/actuator/health",
                                                "/swagger-ui/**",
                                                "/v3/api-docs/**",
                                                "/docs/**")
                                        .permitAll()
                                        .pathMatchers(HttpMethod.POST, "/api/v1/users")
                                        .hasRole("SUPERVISOR")
                                        .pathMatchers(HttpMethod.PUT, "/api/v1/users/**")
                                        .hasRole("SUPERVISOR")
                                        .pathMatchers(HttpMethod.DELETE, "/api/v1/users/**")
                                        .hasRole("SUPERVISOR")
                                        .pathMatchers(HttpMethod.GET, "/api/v1/users")
                                        .hasAnyRole("SUPERVISOR", "ADMIN")
                                        .pathMatchers(
                                                "/api/v1/files/**",
                                                "/api/v1/files",
                                                "/api/v1/notifications/**",
                                                "/api/v1/notifications")
                                        .authenticated()
                                        .pathMatchers(HttpMethod.GET, "/api/v1/**")
                                        .authenticated()
                                        .pathMatchers("/internal/**")
                                        .authenticated()
                                        .pathMatchers("/api/v1/programs/**", "/api/v1/programs")
                                        .hasAnyRole("SUPERVISOR", "ADMIN")
                                        .pathMatchers("/api/v1/courses/**", "/api/v1/courses")
                                        .hasAnyRole("SUPERVISOR", "PROFESSOR", "ADMIN")
                                        .pathMatchers(
                                                HttpMethod.PATCH, "/api/v1/enrollments/*/grade")
                                        .hasAnyRole("SUPERVISOR", "PROFESSOR")
                                        .pathMatchers(
                                                "/api/v1/enrollments/**", "/api/v1/enrollments")
                                        .hasAnyRole("SUPERVISOR", "STUDENT")
                                        .anyExchange()
                                        .denyAll())
                .exceptionHandling(
                        errors ->
                                errors.authenticationEntryPoint(
                                                (exchange, error) ->
                                                        problem(exchange, HttpStatus.UNAUTHORIZED))
                                        .accessDeniedHandler(
                                                (exchange, error) ->
                                                        problem(exchange, HttpStatus.FORBIDDEN)))
                .oauth2ResourceServer(
                        oauth ->
                                oauth.authenticationEntryPoint(
                                                (exchange, error) ->
                                                        problem(exchange, HttpStatus.UNAUTHORIZED))
                                        .jwt(
                                                jwt ->
                                                        jwt.jwtAuthenticationConverter(
                                                                new ReactiveJwtAuthenticationConverterAdapter(
                                                                        converter))))
                .build();
    }

    private Mono<Void> problem(ServerWebExchange exchange, HttpStatus status) {
        var response = exchange.getResponse();
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        if (status == HttpStatus.UNAUTHORIZED)
            response.getHeaders().set("WWW-Authenticate", "Bearer");
        String message =
                status == HttpStatus.UNAUTHORIZED
                        ? "Требуется действующий JWT"
                        : "Недостаточно прав";
        byte[] body =
                ("{\"status\":" + status.value() + ",\"detail\":\"" + message + "\"}")
                        .getBytes(StandardCharsets.UTF_8);
        return response.writeWith(Mono.just(response.bufferFactory().wrap(body)));
    }
}
