package com.bookstore.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record PreviewChapterRequest(
        @NotNull(message = "请输入章序")
        @Min(value = 1, message = "章序必须是大于等于 1 的整数")
        Integer chapterNo,

        @NotBlank(message = "请输入章节标题")
        @Size(max = 200, message = "章节标题不能超过 200 个字")
        String title,

        @NotBlank(message = "请输入章节正文")
        @Size(max = 20000, message = "章节正文不能超过 20000 个字")
        String content
) {}
