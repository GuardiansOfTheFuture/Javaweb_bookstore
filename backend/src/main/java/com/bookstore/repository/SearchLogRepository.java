package com.bookstore.repository;

import com.bookstore.domain.SearchLogEntity;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SearchLogRepository extends JpaRepository<SearchLogEntity, String> {
    /** 60 秒防刷去重预查：命中 (keyword, created_at) 索引的轻量 exists 查询。 */
    boolean existsByKeywordAndCreatedAtAfter(String keyword, LocalDateTime createdAtAfter);

    /**
     * 近 7 天热门聚合：按规范化关键词分组，count 降序 → 最近一次搜索时间降序 → keyword 升序，
     * 排序与 Top N 截断都在数据库层完成；返回行 [keyword(String), count(Long), lastSearchedAt(LocalDateTime)]。
     */
    @Query("select s.keyword, count(s), max(s.createdAt) from SearchLogEntity s "
            + "where s.createdAt >= :since group by s.keyword "
            + "order by count(s) desc, max(s.createdAt) desc, s.keyword asc")
    List<Object[]> findHotKeywords(@Param("since") LocalDateTime since, Pageable pageable);

    /**
     * 零结果搜索词聚合：只统计 result_count = 0 的行（result_count &gt; 0 绝不进报表；
     * 同一词既有 0 又有 &gt;0 结果时只数 0 的那几次），窗口 s.createdAt &gt;= :since，
     * 按 keyword 分组。排序与 Top N 都在数据库层完成：
     * count 降序 → 最近一次零结果搜索时间降序 → keyword 升序；
     * 返回行 [keyword(String), count(Long), lastSearchedAt(LocalDateTime)]。
     */
    @Query("select s.keyword, count(s), max(s.createdAt) from SearchLogEntity s "
            + "where s.resultCount = 0 and s.createdAt >= :since group by s.keyword "
            + "order by count(s) desc, max(s.createdAt) desc, s.keyword asc")
    List<Object[]> findZeroResultKeywords(@Param("since") LocalDateTime since, Pageable pageable);

    /**
     * 保留期清理：批量删除严格早于 cutoff 的日志行，返回删除行数。
     * 调用方传 cutoff = now - 90 天（与零结果报表最长窗口一致），窗口内
     * （created_at &gt;= now-90天）的行绝不误删；须在事务内执行。
     */
    @Modifying
    @Query("delete from SearchLogEntity s where s.createdAt < :cutoff")
    int deleteByCreatedAtBefore(@Param("cutoff") LocalDateTime cutoff);

    /** 知识库维护概览：窗口内零结果搜索的去重关键词个数（单条 count distinct 查询，无 N+1）。 */
    @Query("select count(distinct s.keyword) from SearchLogEntity s "
            + "where s.resultCount = 0 and s.createdAt >= :since")
    long countDistinctZeroResultKeywords(@Param("since") LocalDateTime since);
}
