package ru.itmo.courses.common.api;

import org.springframework.http.ResponseEntity;

import ru.itmo.courses.common.application.PageResult;

import java.util.List;

public final class PageResponses {
    private PageResponses() {}

    public static <T> ResponseEntity<List<T>> of(PageResult<T> page) {
        return ResponseEntity.ok()
                .header("X-Total-Count", Long.toString(page.getTotalElements()))
                .body(page.getContent());
    }
}
