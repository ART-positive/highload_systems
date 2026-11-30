package ru.itmo.courses.common.application;

import java.util.List;
import java.util.function.Function;

public record PageResult<T>(List<T> content, long totalElements, boolean hasNext) {
    public List<T> getContent() {
        return content;
    }

    public long getTotalElements() {
        return totalElements;
    }

    public <R> PageResult<R> map(Function<T, R> mapper) {
        return new PageResult<>(content.stream().map(mapper).toList(), totalElements, hasNext);
    }
}
