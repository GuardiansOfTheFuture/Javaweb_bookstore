package com.bookstore.repository;

import com.bookstore.domain.AdminAuditLogEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.time.LocalDateTime;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** 审计只读：只提供按时间倒序的分页查询，不提供面向用户的删除/修改入口（Repository 基类方法不在接口层暴露给控制器）；
 * 唯一删除是服务端保留期治理（deleteExpiredBefore），前端仍无删除按钮。 */
public interface AdminAuditLogRepository extends JpaRepository<AdminAuditLogEntity, String> {

    /**
     * 后台审计服务端分页 + 动作/关键词筛选（JPQL，H2 与 MySQL 8 通用，与收藏/评价分页同一模式）：
     * - action 精确筛选、q 关键词模糊可叠加；布尔开关避免对 null 参数做 is null 类型推断；
     * - pattern 已由服务层 trim + 小写 + escapeLike 转义并拼好 %pattern%：匹配操作者、动作、
     *   对象类型、对象 id（可空，coalesce 兜底）或摘要子串（大小写不敏感，转义符 '!' 防 %/_ 通配注入）；
     * - createdAt 倒序 + id 倒序稳定兜底，分页由 Pageable 交数据库 LIMIT/OFFSET，
     *   countQuery 与数据查询共用同一 WHERE，totalElements 为筛选后条数。
     */
    @Query(value = "select a from AdminAuditLogEntity a"
            + " where (:hasAction = false or a.action = :action)"
            + " and (:hasPattern = false"
            + "   or lower(a.adminUsername) like :pattern escape '!'"
            + "   or lower(a.action) like :pattern escape '!'"
            + "   or lower(a.targetType) like :pattern escape '!'"
            + "   or lower(coalesce(a.targetId, '')) like :pattern escape '!'"
            + "   or lower(a.summary) like :pattern escape '!')"
            + " order by a.createdAt desc, a.id desc",
            countQuery = "select count(a) from AdminAuditLogEntity a"
                    + " where (:hasAction = false or a.action = :action)"
                    + " and (:hasPattern = false"
                    + "   or lower(a.adminUsername) like :pattern escape '!'"
                    + "   or lower(a.action) like :pattern escape '!'"
                    + "   or lower(a.targetType) like :pattern escape '!'"
                    + "   or lower(coalesce(a.targetId, '')) like :pattern escape '!'"
                    + "   or lower(a.summary) like :pattern escape '!')")
    Page<AdminAuditLogEntity> findPage(@Param("hasAction") boolean hasAction,
                                       @Param("action") String action,
                                       @Param("hasPattern") boolean hasPattern,
                                       @Param("pattern") String pattern,
                                       Pageable pageable);

    /**
     * 审计保留期清理：批量删除 created_at 严格早于 cutoff 的行，返回删除行数。
     * 只由 AdminAuditService 在写新审计成功后机会式调用（默认保留 365 天、下限钳制 30 天）；
     * 保留期内一行不动。JPQL，H2 与 MySQL 8 通用。
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from AdminAuditLogEntity a where a.createdAt < :cutoff")
    int deleteExpiredBefore(@Param("cutoff") LocalDateTime cutoff);
}
