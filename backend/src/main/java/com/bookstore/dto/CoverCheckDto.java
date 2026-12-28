package com.bookstore.dto;

import java.util.List;

/**
 * 后台图书封面健康检查响应（只读报告）：汇总计数 + 问题明细。
 * 口径：okCount + missingCount + fileMissingCount + invalidCount == totalBooks；
 * issues 仅含异常图书，按 bookName、bookId 升序稳定排序；正常图书不进 issues；
 * 只读检查，绝不自动修改 book.image、删除/修改封面文件或联网下载封面，也不暴露服务器绝对路径。
 */
public record CoverCheckDto(
        /** 参与检查的图书总数（全部图书）。 */
        int totalBooks,
        /** 封面正常数量（image 非空、文件名合法且对应普通文件存在）。 */
        int okCount,
        /** 未设置封面数量（image 为 null 或空白）。 */
        int missingCount,
        /** 封面文件缺失数量（文件名合法但 imagesDir 下不是普通文件）。 */
        int fileMissingCount,
        /** 文件名不合法或格式不支持数量。 */
        int invalidCount,
        /** 问题明细：按 bookName 升序、同书名按 bookId 升序。 */
        List<CoverIssue> issues
) {
    /** 单本图书封面问题明细：image 为数据库原值（可能为 null）。 */
    public record CoverIssue(
            String bookId,
            String bookName,
            String image,
            /** MISSING_IMAGE / INVALID_FILENAME / FILE_NOT_FOUND */
            String issue,
            String message
    ) {}
}
