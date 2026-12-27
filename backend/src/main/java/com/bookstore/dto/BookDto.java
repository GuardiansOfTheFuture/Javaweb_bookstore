package com.bookstore.dto;

import com.bookstore.domain.BookEntity;

public record BookDto(
        String id, String name, String author, double price,
        String image, String description, String categoryId, String categoryName,
        Integer stock
) {
    public static BookDto from(BookEntity e) {
        return new BookDto(e.getId(), e.getName(), e.getAuthor(), e.getPrice(),
                e.getImage(), e.getDescription(), e.getCategoryId(), e.getCategoryName(),
                e.getStock());
    }
}
