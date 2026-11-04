package ru.itmo.courses.user.auth;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import ru.itmo.courses.user.repository.UserRepository;
import ru.itmo.courses.common.security.JwtTokens;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Locale;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {
    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final JwtEncoder jwtEncoder;

    @io.swagger.v3.oas.annotations.security.SecurityRequirements
    @PostMapping("/login")
    public Mono<TokenResponse> login(@Valid @RequestBody LoginRequest request) {
        return users.findByEmail(request.email().strip().toLowerCase(Locale.ROOT))
            .filter(user -> user.isActive() && user.getPasswordHash() != null)
            .flatMap(user -> Mono.fromCallable(() -> encoder.matches(request.password(), user.getPasswordHash()))
                .subscribeOn(Schedulers.boundedElastic()).filter(Boolean::booleanValue)
                .map(ok -> new TokenResponse(JwtTokens.issue(jwtEncoder, user.getId(), user.getRole().name()), "Bearer", 900)))
            .switchIfEmpty(Mono.error(new BadCredentialsException("Неверный email или пароль")));
    }
    public record LoginRequest(@NotBlank @Email String email,
        @JsonProperty(access=JsonProperty.Access.WRITE_ONLY) @NotBlank @Size(max=72) String password) {
        @Override public String toString() { return "LoginRequest[credentials hidden]"; }
    }
    public record TokenResponse(String accessToken, String tokenType, int expiresIn) { }
}
