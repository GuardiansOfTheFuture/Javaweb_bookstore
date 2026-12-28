package com.bookstore.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;

public final class AdminRequests {
    private AdminRequests() {}

    public record CategoryRequest(
            @NotBlank(message = "请输入分类名称")
            @Size(max = 100, message = "分类名称过长")
            String name,
            @Size(max = 255, message = "分类描述过长")
            String description
    ) {}

    public record BookRequest(
            @NotBlank(message = "请输入书名")
            @Size(max = 100, message = "书名过长")
            String name,
            @NotBlank(message = "请输入作者")
            @Size(max = 100, message = "作者名过长")
            String author,
            @Positive(message = "价格必须大于 0")
            double price,
            @Size(max = 100)
            String image,
            @Size(max = 255, message = "简介过长")
            String description,
            @NotBlank(message = "请选择分类")
            String categoryId,
            /** 可空：留空表示库存未知；0 表示缺货；>0 表示在售库存。 */
            @Min(value = 0, message = "库存不能为负数")
            Integer stock
    ) {}

    /** 后台图书批量导入请求：dryRun 可空默认 false；books 逐行手工校验，刻意不加 @Valid 以免一行坏整批 400。 */
    public record BookImportRequest(
            Boolean dryRun,
            List<BookImportRow> books
    ) {}

    /**
     * 批量导入单行：price / stock 用 Object 接收，避免某一行写成非数字字符串时 Jackson 解析整包失败导致整批 400；
     * 由 service 逐行校验 price 为 &gt;0 有限数、stock 为 &gt;=0 整数或 null（未知）。
     */
    public record BookImportRow(
            String name,
            String author,
            Object price,
            String categoryId,
            String categoryName,
            Object stock,
            String description,
            String image
    ) {}

    public record FaqRequest(
            @NotBlank(message = "请输入常见问题的问题")
            @Size(max = 200, message = "问题不能超过 200 个字")
            String question,
            @NotBlank(message = "请输入常见问题的回答")
            @Size(max = 2000, message = "回答不能超过 2000 个字")
            String answer,
            @Size(max = 500, message = "关键词不能超过 500 个字")
            String keywords,
            @Min(value = -1000, message = "排序值不能小于 -1000")
            @Max(value = 1000, message = "排序值不能大于 1000")
            Integer sortOrder,
            Boolean enabled
    ) {}

    public record FaqEnabledRequest(
            @NotNull(message = "请指定启用状态")
            Boolean enabled
    ) {}

    /** 后台一键补货：数量必须为正整数（1~9999），非法值 400 人话，不静默当成 0。 */
    public record RestockRequest(
            @NotNull(message = "请输入补货数量")
            @Min(value = 1, message = "补货数量必须大于 0")
            @Max(value = 9999, message = "单次补货数量不能超过 9999")
            Integer quantity
    ) {}
}
