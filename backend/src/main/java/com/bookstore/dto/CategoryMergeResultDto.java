package com.bookstore.dto;

/**
 * 分类合并结果：源分类名（源分类行已删除，故只回传名称快照）、合并后的目标分类
 * （CategoryDto.bookCount 为合并后真实本数）、本次从源分类迁出的图书本数 movedCount。
 */
public record CategoryMergeResultDto(String sourceName, CategoryDto targetCategory, long movedCount) {
}
