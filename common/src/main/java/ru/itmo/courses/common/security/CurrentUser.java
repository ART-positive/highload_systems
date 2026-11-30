package ru.itmo.courses.common.security;

import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.access.AccessDeniedException;

public final class CurrentUser {
    private CurrentUser() { }
    public static boolean hasRole(String role) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_" + role));
    }
    public static long id() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) throw new AccessDeniedException("Требуется аутентификация");
        return Long.parseLong(auth.getName());
    }
    public static void owner(long ownerId) {
        if (!hasRole("SUPERVISOR") && !hasRole("ADMIN") && id() != ownerId)
            throw new AccessDeniedException("Можно изменять только свои данные");
    }
}
