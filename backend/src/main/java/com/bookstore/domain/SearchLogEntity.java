package com.bookstore.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

/**
 * 搜索日志行：只存规范化关键词、本次搜索总结果数、搜索时间。
 * 隐私红线：绝不存 user_id、IP、User-Agent、session、referer 等任何个人信息，表里根本没有这些列。
 */
@Entity
@Table(name = "search_log", indexes = {
        @Index(name = "search_log_keyword_created_at_idx", columnList = "keyword, created_at"),
        // 90 天保留期清理按 created_at 纯时间范围删除，(keyword, created_at) 前缀是 keyword 帮不上
        @Index(name = "search_log_created_at_idx", columnList = "created_at")
})
public class SearchLogEntity {
    @Id
    @Column(name = "id", length = 64, nullable = false)
    private String id;

    @Column(name = "keyword", length = 50, nullable = false)
    private String keyword;

    @Column(name = "result_count", nullable = false)
    private int resultCount;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getKeyword() { return keyword; }
    public void setKeyword(String keyword) { this.keyword = keyword; }
    public int getResultCount() { return resultCount; }
    public void setResultCount(int resultCount) { this.resultCount = resultCount; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
