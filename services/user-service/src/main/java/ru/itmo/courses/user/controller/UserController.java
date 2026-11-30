package ru.itmo.courses.user.controller;

import ru.itmo.courses.user.dto.CreateUserRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import reactor.core.publisher.Mono;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import ru.itmo.courses.user.dto.UserRequest;
import ru.itmo.courses.user.dto.UserResponse;
import ru.itmo.courses.user.service.UserService;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/v1/users")
@Tag(name = "User")
@RequiredArgsConstructor
public class UserController {
    private final UserService service;

    @GetMapping
    @Operation(summary = "Список с пагинацией; размер страницы от 1 до 50")
    @ApiResponse(responseCode = "200",
            content = @Content(mediaType = "application/json",
                    array = @ArraySchema(schema = @Schema(implementation = UserResponse.class))),
            headers = @Header(name = "X-Total-Count", description = "Общее количество записей"))
    public Mono<List<UserResponse>> getUsers(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            ServerHttpResponse response) {
        return service.list(page, size).map(users -> {
            response.getHeaders().set("X-Total-Count", Long.toString(users.getTotalElements()));
            return users.getContent();
        });
    }

    @GetMapping("/{id}")
    @Operation(summary = "Получить по идентификатору")
    @ApiResponse(responseCode = "200",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = UserResponse.class)))
    public Mono<UserResponse> getUser(@PathVariable @Positive long id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Создать")
    @ApiResponse(responseCode = "201",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = UserResponse.class)),
            description = "Создано; Location содержит адрес записи")
    public Mono<UserResponse> createUser(@Valid @RequestBody CreateUserRequest request, ServerHttpResponse response) {
        return service.create(request)
                .doOnNext(user -> response.getHeaders().setLocation(URI.create("/api/v1/users/" + user.id())));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Обновить; active=false деактивирует пользователя")
    @ApiResponse(responseCode = "200",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = UserResponse.class)))
    public Mono<UserResponse> updateUser(@PathVariable @Positive long id, @Valid @RequestBody UserRequest request) {
        return service.update(id, request);
    }

    @PutMapping("/{id}/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Установить пароль пользователя (только супервайзер)")
    public Mono<Void> changePassword(@PathVariable @Positive long id, @Valid @RequestBody PasswordRequest request) {
        return service.changePassword(id, request.password());
    }

    public record PasswordRequest(@com.fasterxml.jackson.annotation.JsonProperty(access = com.fasterxml.jackson.annotation.JsonProperty.Access.WRITE_ONLY)
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(min=10, max=72) String password) {
        @Override public String toString() { return "PasswordRequest[hidden]"; }
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Удалить запись без связанных курсов и зачислений")
    @ApiResponse(responseCode = "204",
            content = @Content, description = "Удалено")
    public Mono<Void> deleteUser(@PathVariable @Positive long id) {
        return service.delete(id);
    }
}
