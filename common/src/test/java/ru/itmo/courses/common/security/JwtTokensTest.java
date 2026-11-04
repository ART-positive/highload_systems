package ru.itmo.courses.common.security;

import org.junit.jupiter.api.Test;
import ru.itmo.courses.common.security.JwtTokens;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import java.time.Instant;
import static org.assertj.core.api.Assertions.*;

class JwtTokensTest {
    private final JwtTokens config = new JwtTokens();
    private final javax.crypto.spec.SecretKeySpec key = config.jwtKey("test-signing-key-with-at-least-32-characters");
    @Test void signedTokenContainsOnlyIdentityAndRole() {
        String token = JwtTokens.issue(config.jwtEncoder(key), 42, "STUDENT");
        var jwt = config.jwtDecoder(key).decode(token).block();
        assertThat(jwt.getSubject()).isEqualTo("42");
        assertThat(jwt.getClaimAsStringList("roles")).containsExactly("STUDENT");
        assertThat(jwt.getClaims()).doesNotContainKeys("password", "passwordHash");
    }
    @Test void expiredWrongIssuerAndWrongSignatureAreRejected() {
        for (String issuer : new String[]{JwtTokens.ISSUER, "untrusted"}) {
            var claims = JwtClaimsSet.builder().issuer(issuer).subject("1")
                .issuedAt(Instant.now().minusSeconds(1000)).expiresAt(issuer.equals(JwtTokens.ISSUER) ? Instant.now().minusSeconds(500) : Instant.now().plusSeconds(500)).build();
            var token = config.jwtEncoder(key).encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
            assertThatThrownBy(() -> config.jwtDecoder(key).decode(token).block()).isInstanceOf(JwtException.class);
        }
        String token = JwtTokens.issue(config.jwtEncoder(config.jwtKey("different-test-key-with-at-least-32-characters")), 1, "SUPERVISOR");
        assertThatThrownBy(() -> config.jwtDecoder(key).decode(token).block()).isInstanceOf(JwtException.class);
        assertThatIllegalArgumentException().isThrownBy(() -> config.jwtKey("short"));
    }
}
