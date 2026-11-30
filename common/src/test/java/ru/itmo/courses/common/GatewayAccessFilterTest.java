package ru.itmo.courses.common;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;
import ru.itmo.courses.common.security.GatewayAccessFilter;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.*;

class GatewayAccessFilterTest {
    private static final String TOKEN = "test-gateway-token-at-least-32-characters";
    private final GatewayAccessFilter filter = new GatewayAccessFilter(TOKEN);

    @Test void validCredentialIsRemovedBeforeController() {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/v1/users")
                .header(GatewayAccessFilter.HEADER, TOKEN));
        var called = new AtomicBoolean();
        filter.filter(exchange, forwarded -> {
            assertThat(forwarded.getRequest().getHeaders().get(GatewayAccessFilter.HEADER)).isNull();
            called.set(true);
            return Mono.empty();
        }).block();
        assertThat(called).isTrue();
    }

    @Test void duplicateCredentialsAreRejected() {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/v1/users")
                .header(GatewayAccessFilter.HEADER, TOKEN, "forged"));
        filter.filter(exchange, forwarded -> Mono.error(new AssertionError("Request must be rejected"))).block();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test void emptyAndShortSecretsFailAtStartup() {
        for (String token : new String[]{"", " ".repeat(32), "short"}) {
            assertThatIllegalArgumentException().isThrownBy(() -> new GatewayAccessFilter(token));
        }
    }
}
