package ru.itmo.courses.common.security;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.springframework.util.Assert;

@Configuration
public class JwtTokens {
    public static final String ISSUER = "course-management";
    @Bean
    SecretKeySpec jwtKey(@Value("${app.jwt.secret}") String secret) {
        Assert.isTrue(secret.getBytes(StandardCharsets.UTF_8).length >= 32, "JWT secret must contain at least 32 bytes");
        return new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }
    @Bean
    JwtEncoder jwtEncoder(SecretKeySpec key) { return new NimbusJwtEncoder(new ImmutableSecret<>(key)); }
    @Bean
    org.springframework.security.oauth2.jwt.ReactiveJwtDecoder jwtDecoder(SecretKeySpec key) {
        var decoder = NimbusReactiveJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(ISSUER));
        return decoder;
    }
    public static String issue(JwtEncoder encoder, long id, String role) {
        Instant now = Instant.now();
        var claims = JwtClaimsSet.builder().issuer(ISSUER).subject(Long.toString(id))
                .issuedAt(now).expiresAt(now.plusSeconds(900)).claim("roles", java.util.List.of(role)).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }
}
