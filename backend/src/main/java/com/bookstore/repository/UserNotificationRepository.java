package com.bookstore.repository;

import com.bookstore.domain.UserNotificationEntity;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserNotificationRepository extends JpaRepository<UserNotificationEntity, String> {

    /**
     * 本人通知服务端分页 + 未读/关键词筛选（JPQL，H2 与 MySQL 8 通用，与审计日志分页同一模式）：
     * - userId 只取登录态，仅本人行；unreadOnly 与 q 关键词模糊可叠加；
     * - pattern 已由服务层 trim + 小写 + escapeLike 转义并拼好 %pattern%：匹配标题、正文、类型或
     *   关联订单 id（可空，coalesce 兜底）子串（大小写不敏感，转义符 '!' 防 %/_ 通配注入）；
     * - createdAt 倒序 + id 倒序稳定兜底，分页由 Pageable 交数据库 LIMIT/OFFSET，
     *   countQuery 与数据查询共用同一 WHERE，totalElements 为筛选后条数。
     */
    @Query(value = "select n from UserNotificationEntity n"
            + " where n.userId = :userId"
            + " and (:unreadOnly = false or n.isRead is null or n.isRead = false)"
            + " and (:hasPattern = false"
            + "   or lower(n.title) like :pattern escape '!'"
            + "   or lower(n.content) like :pattern escape '!'"
            + "   or lower(n.type) like :pattern escape '!'"
            + "   or lower(coalesce(n.relatedOrderId, '')) like :pattern escape '!')"
            + " order by n.createdAt desc, n.id desc",
            countQuery = "select count(n) from UserNotificationEntity n"
                    + " where n.userId = :userId"
                    + " and (:unreadOnly = false or n.isRead is null or n.isRead = false)"
                    + " and (:hasPattern = false"
                    + "   or lower(n.title) like :pattern escape '!'"
                    + "   or lower(n.content) like :pattern escape '!'"
                    + "   or lower(n.type) like :pattern escape '!'"
                    + "   or lower(coalesce(n.relatedOrderId, '')) like :pattern escape '!')")
    Page<UserNotificationEntity> findPage(@Param("userId") String userId,
                                          @Param("unreadOnly") boolean unreadOnly,
                                          @Param("hasPattern") boolean hasPattern,
                                          @Param("pattern") String pattern,
                                          Pageable pageable);

    long countByUserIdAndIsRead(String userId, Boolean isRead);

    /** 本人通知定位：他人与不存在的 id 都得到 Optional.empty()，由服务层统一 404。 */
    Optional<UserNotificationEntity> findByIdAndUserId(String id, String userId);

    /** 原子批量把本人未读行置为已读，返回本次真正更新的条数（不含此前已读行）。 */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update UserNotificationEntity n set n.isRead = true, n.readAt = :now "
            + "where n.userId = :userId and (n.isRead is null or n.isRead = false)")
    int markAllUnreadAsRead(@Param("userId") String userId, @Param("now") LocalDateTime now);

    /**
     * 已读通知保留期清理：批量删除本人已读且 coalesce(readAt, createdAt) 严格早于 cutoff 的行，
     * 返回删除行数。未读行（含 is_read 为 null 的历史行）绝不删；只删 userId 本人的行；
     * read_at 为空的历史已读行退回按 created_at 判定。JPQL，H2 与 MySQL 8 通用。
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from UserNotificationEntity n where n.userId = :userId and n.isRead = true "
            + "and coalesce(n.readAt, n.createdAt) < :cutoff")
    int deleteExpiredReadByUserId(@Param("userId") String userId, @Param("cutoff") LocalDateTime cutoff);
}
