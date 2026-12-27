package com.bookstore.dto;

import com.bookstore.domain.FaqEntity;

public record FaqDto(String id, String question, String answer, String keywords,
                     int sortOrder, boolean enabled, String createdAt, String updatedAt) {
    public static FaqDto from(FaqEntity e) {
        return new FaqDto(e.getId(), e.getQuestion(), e.getAnswer(), e.getKeywords(),
                e.getSortOrder(), e.isEnabled(),
                e.getCreatedAt() == null ? null : e.getCreatedAt().toString(),
                e.getUpdatedAt() == null ? null : e.getUpdatedAt().toString());
    }
}
