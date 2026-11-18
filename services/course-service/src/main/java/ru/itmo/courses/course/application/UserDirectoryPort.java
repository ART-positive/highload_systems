package ru.itmo.courses.course.application;

import ru.itmo.courses.user.dto.UserResponse;
import ru.itmo.courses.user.model.UserRole;

public interface UserDirectoryPort {
    UserResponse getUser(long id);

    UserResponse requireActive(long id, UserRole role);
}
