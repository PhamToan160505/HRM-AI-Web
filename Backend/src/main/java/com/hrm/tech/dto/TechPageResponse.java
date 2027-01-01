package com.hrm.tech.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Collections;
import java.util.List;

/**
 * DTO phản hồi phân trang thống nhất cho các danh sách trong phân hệ Phòng Công nghệ.
 * Tương thích cấu trúc Spring Page (content, number, size, totalElements, totalPages, first, last).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TechPageResponse<T> {

    private List<T> content;
    private int number;
    private int size;
    private long totalElements;
    private int totalPages;
    private boolean first;
    private boolean last;

    public static <T> TechPageResponse<T> of(List<T> filteredItems, int page, int size) {
        List<T> safeList = filteredItems == null ? Collections.emptyList() : filteredItems;
        int safeSize = Math.max(1, Math.min(size, 100));
        long totalElements = safeList.size();
        int totalPages = totalElements == 0 ? 0 : (int) Math.ceil((double) totalElements / safeSize);
        int safePage = totalPages == 0 ? 0 : Math.max(0, Math.min(page, totalPages - 1));

        List<T> slice;
        if (totalElements == 0) {
            slice = Collections.emptyList();
        } else {
            int fromIndex = safePage * safeSize;
            int toIndex = (int) Math.min(totalElements, fromIndex + safeSize);
            slice = List.copyOf(safeList.subList(fromIndex, toIndex));
        }

        return TechPageResponse.<T>builder()
                .content(slice)
                .number(safePage)
                .size(safeSize)
                .totalElements(totalElements)
                .totalPages(totalPages)
                .first(safePage == 0)
                .last(totalPages == 0 || safePage >= totalPages - 1)
                .build();
    }
}
