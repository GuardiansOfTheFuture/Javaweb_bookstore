package com.bookstore.dto;

import com.bookstore.domain.CategoryEntity;

public record CategoryDto(String id, String name, String description, long bookCount) {
    /** 单实体转换默认 0 本（新建分类即为此场景）；列表聚合请用双参入口传入真实计数。 */
    public static CategoryDto from(CategoryEntity e) {
        return from(e, 0L);
    }

    public static CategoryDto from(CategoryEntity e, long bookCount) {
        return new CategoryDto(e.getId(), e.getName(), e.getDescription(), bookCount);
    }
}
