package ru.itmo.courses.user.auth;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.*;

import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {
    private final ru.itmo.courses.user.application.LoginService service;

    @io.swagger.v3.oas.annotations.security.SecurityRequirements
    @PostMapping("/login")
    public Mono<TokenResponse> login(@Valid @RequestBody LoginRequest request) {
        return service.login(request.email(), request.password())
                .map(token -> new TokenResponse(token, "Bearer", 900));
    }

    public record LoginRequest(
            @NotBlank @Email String email,
            @JsonProperty(access = JsonProperty.Access.WRITE_ONLY) @NotBlank @Size(max = 72)
                    String password) {
        @Override
        public String toString() {
            return "LoginRequest[credentials hidden]";
        }
    }

    public record TokenResponse(String accessToken, String tokenType, int expiresIn) {}
}
