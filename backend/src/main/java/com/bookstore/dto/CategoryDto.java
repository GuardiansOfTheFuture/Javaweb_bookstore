package com.bookstore.dto;

import com.bookstore.domain.CategoryEntity;

public record CategoryDto(String id, String name, String description) {
    public static CategoryDto from(CategoryEntity e) {
        return new CategoryDto(e.getId(), e.getName(), e.getDescription());
    }
}
