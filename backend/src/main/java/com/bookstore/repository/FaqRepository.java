package com.bookstore.repository;

import com.bookstore.domain.FaqEntity;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface FaqRepository extends JpaRepository<FaqEntity, String> {
    /** Retrieval reads only enabled rows in display order; ties keep stable sort order. */
    List<FaqEntity> findByEnabledTrueOrderBySortOrderAscCreatedAtAscIdAsc();

    /** Enabled FAQ row count for the admin knowledge overview card. */
    long countByEnabledTrue();

    /**
     * 后台 FAQ 列表服务端分页 + 关键词/启停筛选（JPQL，H2 与 MySQL 8 通用，与地址簿/审计分页同一模式）：
     * pattern 已由服务层 trim + 小写 + escapeLike 转义并拼好 %pattern%，匹配问题/回答/关键词
     * （keywords 可空 coalesce 兜底）子串，转义符 '!' 防 %/_ 通配注入；hasEnabled=false 时
     * 不按启停筛选（含停用行，供重新启用/编辑）；排序与旧全量列表一致
     * （sortOrder 升序、createdAt 升序、id 升序），countQuery 与数据查询共用同一 WHERE，
     * totalElements 为筛选后条数。知识库检索仍走 findByEnabledTrue...，口径不变。
     */
    @Query(value = "select f from FaqEntity f"
            + " where (:hasEnabled = false or f.enabled = :enabled)"
            + " and (:hasPattern = false"
            + "   or lower(f.question) like :pattern escape '!'"
            + "   or lower(f.answer) like :pattern escape '!'"
            + "   or lower(coalesce(f.keywords, '')) like :pattern escape '!')"
            + " order by f.sortOrder asc, f.createdAt asc, f.id asc",
            countQuery = "select count(f) from FaqEntity f"
                    + " where (:hasEnabled = false or f.enabled = :enabled)"
                    + " and (:hasPattern = false"
                    + "   or lower(f.question) like :pattern escape '!'"
                    + "   or lower(f.answer) like :pattern escape '!'"
                    + "   or lower(coalesce(f.keywords, '')) like :pattern escape '!')")
    Page<FaqEntity> findPage(@Param("hasPattern") boolean hasPattern,
                             @Param("pattern") String pattern,
                             @Param("hasEnabled") boolean hasEnabled,
                             @Param("enabled") boolean enabled,
                             Pageable pageable);
}
