package ru.itmo.courses.user.adapter;

import io.r2dbc.spi.Row;

import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;

import lombok.RequiredArgsConstructor;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;

import reactor.core.publisher.*;

import ru.itmo.courses.common.application.PageQuery;
import ru.itmo.courses.user.model.*;
import ru.itmo.courses.user.repository.UserRepository;

@Repository
@RequiredArgsConstructor
public class R2dbcUserRepository implements UserRepository {
    private final DatabaseClient db;
    private final Validator validator;

    private AppUser map(Row row) {
        var user =
                new AppUser(
                        row.get("full_name", String.class),
                        row.get("email", String.class),
                        UserRole.valueOf(row.get("role", String.class)),
                        row.get("active", Boolean.class));
        user.setId(row.get("id", Long.class));
        user.setReferenced(row.get("referenced", Boolean.class));
        user.setPasswordHash(row.get("password_hash", String.class));
        return user;
    }

    public Mono<AppUser> findById(Long id) {
        return db.sql("SELECT * FROM app_user WHERE id=:id")
                .bind("id", id)
                .map((row, m) -> map(row))
                .one();
    }

    public Mono<AppUser> findByEmail(String email) {
        return db.sql("SELECT * FROM app_user WHERE email=:email")
                .bind("email", email)
                .map((row, m) -> map(row))
                .one();
    }

    public Mono<AppUser> findLockedById(long id) {
        return db.sql("SELECT * FROM app_user WHERE id=:id FOR UPDATE")
                .bind("id", id)
                .map((row, m) -> map(row))
                .one();
    }

    public Flux<AppUser> findAllBy(PageQuery page) {
        return db.sql("SELECT * FROM app_user ORDER BY id LIMIT :size OFFSET :offset")
                .bind("size", page.getPageSize())
                .bind("offset", page.getOffset())
                .map((row, m) -> map(row))
                .all();
    }

    public Mono<Boolean> existsByRole(UserRole role) {
        return db.sql("SELECT EXISTS(SELECT 1 FROM app_user WHERE role=:role) AS found")
                .bind("role", role.name())
                .map((row, m) -> row.get("found", Boolean.class))
                .one();
    }

    public Mono<Long> count() {
        return db.sql("SELECT count(*) AS total FROM app_user")
                .map((row, m) -> row.get("total", Long.class))
                .one();
    }

    public Mono<Void> delete(AppUser user) {
        return db.sql("DELETE FROM app_user WHERE id=:id")
                .bind("id", user.getId())
                .fetch()
                .rowsUpdated()
                .then();
    }

    public Mono<AppUser> save(AppUser user) {
        return Mono.defer(
                () -> {
                    var violations = validator.validate(user);
                    if (!violations.isEmpty())
                        return Mono.error(new ConstraintViolationException(violations));
                    String sql =
                            user.getId() == null
                                    ? "INSERT INTO"
                                          + " app_user(full_name,email,role,active,referenced,password_hash)"
                                          + " VALUES(:name,:email,:role,:active,:referenced,:hash)"
                                          + " RETURNING *"
                                    : "UPDATE app_user SET"
                                          + " full_name=:name,email=:email,role=:role,active=:active,referenced=:referenced,password_hash=:hash"
                                          + " WHERE id=:id RETURNING *";
                    var query =
                            db.sql(sql)
                                    .bind("name", user.getFullName())
                                    .bind("email", user.getEmail())
                                    .bind("role", user.getRole().name())
                                    .bind("active", user.isActive())
                                    .bind("referenced", user.isReferenced());
                    query =
                            user.getPasswordHash() == null
                                    ? query.bindNull("hash", String.class)
                                    : query.bind("hash", user.getPasswordHash());
                    if (user.getId() != null) query = query.bind("id", user.getId());
                    return query.map((row, m) -> map(row)).one();
                });
    }
}
