package ru.itmo.courses.common.security;

import org.springframework.stereotype.Component;

import ru.itmo.courses.common.application.Actor;

@Component
public class SpringActor implements Actor {
    public long id() {
        return CurrentUser.id();
    }

    public boolean hasRole(String role) {
        return CurrentUser.hasRole(role);
    }

    public void owner(long ownerId) {
        CurrentUser.owner(ownerId);
    }
}
