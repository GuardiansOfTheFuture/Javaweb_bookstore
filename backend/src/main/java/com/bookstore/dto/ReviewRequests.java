package com.bookstore.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** 评价请求体：只有 rating 与 content，绝不接受 userId / username（未知字段一律忽略）。
 *  content 的 1~1000 字上限按「去首尾空白后」计算，统一在 BookReviewService.cleanContent 里校验，
 *  这里只挡空/全空白，避免 @Size 按含空白的原始长度误判。 */
public final class ReviewRequests {
    private ReviewRequests() {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ReviewRequest(
            @NotNull(message = "请选择 1 到 5 星评分")
            @Min(value = 1, message = "评分只能是 1 到 5 星，请重新选择")
            @Max(value = 5, message = "评分只能是 1 到 5 星，请重新选择")
            Integer rating,
            @NotBlank(message = "请写下评价内容")
            String content
    ) {}
}
