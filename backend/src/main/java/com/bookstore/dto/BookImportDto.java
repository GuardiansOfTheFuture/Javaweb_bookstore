package com.bookstore.dto;

import java.util.List;

/**
 * 后台图书批量导入响应：results 顺序与输入 books 完全一致，index 为 1 起行号。
 * bookId 仅在 success=true 且 dryRun=false（真实入库）时非空；dryRun 成功行 bookId 恒为 null。
 */
public record BookImportDto(
        boolean dryRun,
        int total,
        int successCount,
        int failureCount,
        List<Item> results
) {
    public record Item(
            int index,
            String name,
            boolean success,
            String bookId,
            String message
    ) {}
}
