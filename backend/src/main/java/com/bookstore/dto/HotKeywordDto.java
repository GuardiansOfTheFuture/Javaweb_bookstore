package com.bookstore.dto;

/** 热门搜索词项：规范化后的关键词与近 7 天真实搜索次数。 */
public record HotKeywordDto(String keyword, long count) {
}
