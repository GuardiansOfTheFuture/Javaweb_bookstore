package com.bookstore.dto;

import java.time.LocalDateTime;

/**
 * 后台零结果搜索词项：规范化后的关键词、窗口内 result_count=0 的真实搜索次数、
 * 这些零结果行里最近一次搜索时间（上海墙钟 LocalDateTime）。
 */
public record ZeroResultKeywordDto(String keyword, long count, LocalDateTime lastSearchedAt) {
}
