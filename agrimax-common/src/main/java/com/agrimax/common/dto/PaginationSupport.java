package com.agrimax.common.dto;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;

import java.util.List;

/**
 * Enforces bounded pagination while preserving {@code ApiResponse<List<T>>} JSON shape
 * and exposing pagination metadata via standard response headers.
 */
public final class PaginationSupport {

    public static final int DEFAULT_PAGE_SIZE = 50;
    public static final int MAX_PAGE_SIZE = 100;

    private PaginationSupport() {}

    public static Pageable bounded(int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        return PageRequest.of(safePage, safeSize);
    }

    public static <T> ResponseEntity<ApiResponse<List<T>>> ok(
            Page<T> page, String messageEn, String messageUr) {
        return ResponseEntity.ok()
                .header("X-Total-Count", String.valueOf(page.getTotalElements()))
                .header("X-Total-Pages", String.valueOf(page.getTotalPages()))
                .header("X-Page", String.valueOf(page.getNumber()))
                .header("X-Page-Size", String.valueOf(page.getSize()))
                .body(ApiResponse.success(page.getContent(), messageEn, messageUr));
    }
}
