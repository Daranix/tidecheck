package io.tidecheck.api;

import java.util.List;

public record PageView<T>(
        List<T> items,
        long totalItems,
        int totalPages,
        int page,
        int size) {

    public static final int DEFAULT_PAGE = 1;
    public static final int DEFAULT_SIZE = 100;
    public static final int MAX_SIZE = 500;

    public static int normalizePage(Integer page) {
        return page == null || page < 1 ? DEFAULT_PAGE : page;
    }

    public static int normalizeSize(Integer size) {
        if (size == null || size < 1) {
            return DEFAULT_SIZE;
        }
        return Math.min(MAX_SIZE, size);
    }

    public static <T> PageView<T> of(List<T> pageItems, long totalItems, Integer page, Integer size) {
        int resolvedPage = normalizePage(page);
        int resolvedSize = normalizeSize(size);
        int totalPages = Math.max(1, (int) Math.ceil((double) totalItems / resolvedSize));
        return new PageView<>(pageItems, totalItems, totalPages, resolvedPage, resolvedSize);
    }

    public static <T> PageView<T> slice(List<T> allItems, Integer page, Integer size) {
        int resolvedPage = normalizePage(page);
        int resolvedSize = normalizeSize(size);
        long totalItems = allItems.size();
        int totalPages = Math.max(1, (int) Math.ceil((double) totalItems / resolvedSize));
        int effectivePage = Math.min(resolvedPage, totalPages);
        int fromIndex = Math.min(allItems.size(), (effectivePage - 1) * resolvedSize);
        int toIndex = Math.min(allItems.size(), fromIndex + resolvedSize);
        return new PageView<>(
                allItems.subList(fromIndex, toIndex),
                totalItems,
                totalPages,
                effectivePage,
                resolvedSize);
    }
}
