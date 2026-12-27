package com.bookstore.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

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
}
