package ru.itmo.courses.gateway;

import static org.springframework.cloud.gateway.support.ServerWebExchangeUtils.GATEWAY_ROUTE_ATTR;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.Assert;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;

@Component
public class GatewayCredentialsFilter implements GlobalFilter, Ordered {
    private static final String GATEWAY_HEADER = "X-Gateway-Token";
    private static final String SERVICE_HEADER = "X-Service-Token";
    private final Map<String, String> tokens;
    private final byte[] courseClientToken;

    public GatewayCredentialsFilter(
            @Value("${app.gateway.user-token}") String userToken,
            @Value("${app.gateway.course-token}") String courseToken,
            @Value("${app.gateway.course-client-token}") String courseClientToken,
            @Value("${app.gateway.file-token}") String fileToken,
            @Value("${app.gateway.notification-token}") String notificationToken) {
        for (String token :
                new String[] {
                    userToken, courseToken, courseClientToken, fileToken, notificationToken
                }) {
            Assert.isTrue(
                    token.length() >= 32 && !token.isBlank(),
                    "Gateway tokens must contain at least 32 characters");
        }
        Assert.isTrue(
                new java.util.HashSet<>(
                                        java.util.List.of(
                                                userToken,
                                                courseToken,
                                                courseClientToken,
                                                fileToken,
                                                notificationToken))
                                .size()
                        == 5,
                "Gateway tokens must be different");
        this.tokens =
                Map.of(
                        "users",
                        userToken,
                        "user-docs",
                        userToken,
                        "user-reference",
                        userToken,
                        "auth",
                        userToken,
                        "courses",
                        courseToken,
                        "course-docs",
                        courseToken,
                        "files",
                        fileToken,
                        "file-docs",
                        fileToken,
                        "notifications",
                        notificationToken,
                        "notification-docs",
                        notificationToken);
        this.courseClientToken = courseClientToken.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        Route route = exchange.getRequiredAttribute(GATEWAY_ROUTE_ATTR);
        String token = tokens.get(route.getId());
        var supplied = exchange.getRequest().getHeaders().get(SERVICE_HEADER);
        boolean internalAllowed =
                supplied != null
                        && supplied.size() == 1
                        && MessageDigest.isEqual(
                                courseClientToken,
                                supplied.getFirst().getBytes(StandardCharsets.UTF_8));
        if (token == null || (route.getId().equals("user-reference") && !internalAllowed)) {
            var response = exchange.getResponse();
            response.setStatusCode(HttpStatus.FORBIDDEN);
            response.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
            byte[] body =
                    """
                    {"title":"Forbidden","status":403,"detail":"Нет доступа к внутреннему маршруту"}
                    """
                            .getBytes(StandardCharsets.UTF_8);
            return response.writeWith(Mono.just(response.bufferFactory().wrap(body)));
        }
        // Клиент не может передать свой секрет сервису или подменить заголовок Gateway.
        var request =
                exchange.getRequest()
                        .mutate()
                        .headers(
                                headers -> {
                                    headers.remove(SERVICE_HEADER);
                                    headers.set(GATEWAY_HEADER, token);
                                })
                        .build();
        return chain.filter(exchange.mutate().request(request).build());
    }

    @Override
    public int getOrder() {
        return -100;
    }
}
