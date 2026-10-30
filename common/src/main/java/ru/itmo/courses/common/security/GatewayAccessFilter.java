package ru.itmo.courses.common.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.Assert;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class GatewayAccessFilter implements WebFilter {
    public static final String HEADER = "X-Gateway-Token";
    private final byte[] token;

    public GatewayAccessFilter(@Value("${app.gateway.token}") String token) {
        Assert.isTrue(token.length() >= 32 && !token.isBlank(), "Gateway token must contain at least 32 characters");
        this.token = token.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        var values = exchange.getRequest().getHeaders().get(HEADER);
        if (values != null && values.size() == 1
                && MessageDigest.isEqual(token, values.getFirst().getBytes(StandardCharsets.UTF_8))) {
            return chain.filter(exchange.mutate().request(request -> request.headers(headers -> headers.remove(HEADER))).build());
        }
        var response = exchange.getResponse();
        response.setStatusCode(HttpStatus.FORBIDDEN);
        response.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        byte[] body = """
                {"title":"Forbidden","status":403,"detail":"Обращайтесь к сервису через Gateway"}
                """.getBytes(StandardCharsets.UTF_8);
        return response.writeWith(Mono.just(response.bufferFactory().wrap(body)));
    }
}
