package ru.itmo.courses.common.application;

public record PageQuery(int page, int size) {
    public PageQuery {
        if (page < 0 || size < 1 || size > 50)
            throw new IllegalArgumentException("page >= 0, size от 1 до 50");
    }

    public static PageQuery page(int page, int size) {
        return new PageQuery(page, size);
    }

    public static PageQuery cursor(long afterId, int size) {
        if (afterId < 0) throw new IllegalArgumentException("afterId >= 0");
        return page(0, size);
    }

    public int getPageSize() {
        return size;
    }

    public long getOffset() {
        return Math.multiplyExact((long) page, size);
    }
}
