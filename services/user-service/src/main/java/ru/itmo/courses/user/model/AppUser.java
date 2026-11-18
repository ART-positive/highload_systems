package ru.itmo.courses.user.model;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class AppUser {
    private Long id;

    @NotBlank
    @Size(max = 150)
    private String fullName;

    @NotBlank
    @Email
    @Size(max = 254)
    private String email;

    @NotNull private UserRole role;
    private boolean active;
    private boolean referenced;

    private String passwordHash;

    public AppUser(String fullName, String email, UserRole role, boolean active) {
        this.fullName = fullName;
        this.email = email;
        this.role = role;
        this.active = active;
    }
}
