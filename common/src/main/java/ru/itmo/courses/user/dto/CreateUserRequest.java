package ru.itmo.courses.user.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.*;
import ru.itmo.courses.user.model.UserRole;

public record CreateUserRequest(
    @NotBlank @Size(max=150) String fullName,
    @NotBlank @Email @Size(max=254) String email,
    @NotNull UserRole role,
    @NotNull Boolean active,
    @JsonProperty(access=JsonProperty.Access.WRITE_ONLY) @NotBlank @Size(min=10,max=72) String password) {
    @Override public String toString() { return "CreateUserRequest[credentials hidden]"; }
}
