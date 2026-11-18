package ru.itmo.courses.gateway;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.cloud.gateway.support.ServerWebExchangeUtils.GATEWAY_ROUTE_ATTR;

import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;

import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

class GatewayCredentialsFilterTest {
    private static final String USER_TOKEN = "test-user-gateway-token-at-least-32-characters";
    private static final String COURSE_TOKEN = "test-course-gateway-token-at-least-32-characters";
    private static final String CLIENT_TOKEN = "test-course-client-token-at-least-32-characters";
    private final GatewayCredentialsFilter filter =
            new GatewayCredentialsFilter(
                    USER_TOKEN,
                    COURSE_TOKEN,
                    CLIENT_TOKEN,
                    "test-file-token-at-least-32-characters",
                    "test-notification-token-at-least-32-characters");

    @Test
    void publicRoutesReplaceForgedHeadersAndRemoveClientCredentials() {
        for (var route :
                Map.of(
                                "users",
                                USER_TOKEN,
                                "user-docs",
                                USER_TOKEN,
                                "courses",
                                COURSE_TOKEN,
                                "course-docs",
                                COURSE_TOKEN)
                        .entrySet()) {
            var exchange =
                    exchange(
                            route.getKey(),
                            MockServerHttpRequest.get("/api/v1/users")
                                    .header("X-Gateway-Token", "forged", "also-forged")
                                    .header("X-Service-Token", CLIENT_TOKEN));
            var called = new AtomicBoolean();
            filter.filter(
                            exchange,
                            forwarded -> {
                                assertThat(
                                                forwarded
                                                        .getRequest()
                                                        .getHeaders()
                                                        .get("X-Gateway-Token"))
                                        .containsExactly(route.getValue());
                                assertThat(
                                                forwarded
                                                        .getRequest()
                                                        .getHeaders()
                                                        .get("X-Service-Token"))
                                        .isNull();
                                called.set(true);
                                return Mono.empty();
                            })
                    .block();
            assertThat(called).isTrue();
        }
    }

    @Test
    void internalRouteRequiresSeparateServiceCredential() {
        for (String token : new String[] {"", "forged", USER_TOKEN, COURSE_TOKEN}) {
            var exchange =
                    exchange(
                            "user-reference",
                            MockServerHttpRequest.put("/internal/users/1/reference")
                                    .header("X-Service-Token", token)
                                    .header("X-Gateway-Token", USER_TOKEN));
            filter.filter(
                            exchange,
                            forwarded -> Mono.error(new AssertionError("Request must be rejected")))
                    .block();
            assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        }
        var exchange =
                exchange(
                        "user-reference",
                        MockServerHttpRequest.put("/internal/users/1/reference")
                                .header("X-Service-Token", CLIENT_TOKEN));
        var called = new AtomicBoolean();
        filter.filter(
                        exchange,
                        forwarded -> {
                            assertThat(
                                            forwarded
                                                    .getRequest()
                                                    .getHeaders()
                                                    .getFirst("X-Gateway-Token"))
                                    .isEqualTo(USER_TOKEN);
                            assertThat(forwarded.getRequest().getHeaders().get("X-Service-Token"))
                                    .isNull();
                            called.set(true);
                            return Mono.empty();
                        })
                .block();
        assertThat(called).isTrue();
    }

    @Test
    void unknownRoutesFailClosedAndSecretsMustDiffer() {
        var exchange = exchange("unconfigured", MockServerHttpRequest.get("/anything"));
        filter.filter(
                        exchange,
                        forwarded -> Mono.error(new AssertionError("Request must be rejected")))
                .block();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThatIllegalArgumentException()
                .isThrownBy(
                        () ->
                                new GatewayCredentialsFilter(
                                        USER_TOKEN,
                                        USER_TOKEN,
                                        CLIENT_TOKEN,
                                        USER_TOKEN,
                                        COURSE_TOKEN));
        assertThatIllegalArgumentException()
                .isThrownBy(
                        () ->
                                new GatewayCredentialsFilter(
                                        "", COURSE_TOKEN, CLIENT_TOKEN, USER_TOKEN, COURSE_TOKEN));
    }

    private MockServerWebExchange exchange(
            String routeId, MockServerHttpRequest.BaseBuilder<?> request) {
        var exchange = MockServerWebExchange.from(request);
        exchange.getAttributes()
                .put(
                        GATEWAY_ROUTE_ATTR,
                        Route.async()
                                .id(routeId)
                                .uri("http://localhost:8081")
                                .predicate(ignored -> true)
                                .build());
        return exchange;
    }
}
