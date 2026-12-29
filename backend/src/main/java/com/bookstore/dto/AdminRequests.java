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

    /** 后台分类合并请求：目标分类 id 必填非空白；服务层再 trim 并校验存在性（404）与非自身（400）。 */
    public record MergeCategoryRequest(
            @NotBlank(message = "请选择目标分类")
            @Size(max = 40, message = "目标分类 id 过长")
            String targetCategoryId
    ) {}

    /** 后台分类移动请求：direction 必填非空白（缺失/空白 @Valid 400），up/down 取值由服务层校验（400 人话）。 */
    public record MoveCategoryRequest(
            @NotBlank(message = "请指定移动方向（up 或 down）")
            @Size(max = 10, message = "移动方向参数不合法")
            String direction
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

    /**
     * 后台订单批量确认发货请求：放在 AdminRequests 与 BookImportRequest 保持同处管理。
     * 只对集合本身做 Bean Validation（null 拒绝「请至少选择一笔订单」、上限 100 笔），
     * 刻意不对 List 元素加 @NotBlank：空白/null 元素要进入逐单失败报告，不能整批 400；
     * 空数组与超 100 笔的精确文案同时由 OrderService 手动兜底校验。
     */
    public record ConfirmBatchRequest(
            @NotNull(message = "请至少选择一笔订单")
            @Size(max = 100, message = "一次最多批量发货 100 笔")
            List<String> orderIds
    ) {}
}
