package com.bookstore.dto;

import com.bookstore.domain.CategoryEntity;

public record CategoryDto(String id, String name, String description, long bookCount, int sortOrder) {
    /** 兼容旧四参直接构造调用；sortOrder 默认 0（正常出口均走 from 取实体真实值）。 */
    public CategoryDto(String id, String name, String description, long bookCount) {
        this(id, name, description, bookCount, 0);
    }

    /** 单实体转换默认 0 本（新建分类即为此场景）；列表聚合请用双参入口传入真实计数。 */
    public static CategoryDto from(CategoryEntity e) {
        return from(e, 0L);
    }

    public static CategoryDto from(CategoryEntity e, long bookCount) {
        return new CategoryDto(e.getId(), e.getName(), e.getDescription(), bookCount, e.getSortOrder());
    }
}
