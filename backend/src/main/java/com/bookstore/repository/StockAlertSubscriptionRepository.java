package com.bookstore.repository;

import com.bookstore.domain.StockAlertSubscriptionEntity;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StockAlertSubscriptionRepository extends JpaRepository<StockAlertSubscriptionEntity, String> {
    /** 本人订阅列表，按订阅时间倒序（同刻 id 倒序兜底，稳定可复现）。 */
    List<StockAlertSubscriptionEntity> findByUserIdOrderByCreatedAtDescIdDesc(String userId);

    /** 幂等订阅/取消/状态查询的定位键，userId 只来自登录会话。 */
    Optional<StockAlertSubscriptionEntity> findByUserIdAndBookId(String userId, String bookId);

    /** 到货触发时只查该书尚未通知过的订阅行（notified_at IS NULL），按创建先后稳定处理。 */
    List<StockAlertSubscriptionEntity> findByBookIdAndNotifiedAtIsNullOrderByCreatedAtAscIdAsc(String bookId);

    /**
     * 清理本人失效订阅行（图书已被后台删除，软引用无外键）：读取列表前先删残留，
     * 与收藏 deleteStaleByUserId 同一口径，不返回幽灵书、不 500。
     */
    @Modifying
    @Query("delete from StockAlertSubscriptionEntity s where s.userId = :userId"
            + " and not exists (select b.id from BookEntity b where b.id = s.bookId)")
    int deleteStaleByUserId(@Param("userId") String userId);

    /**
     * 「我的到货提醒」服务端分页 + 关键词搜索（JPQL，H2 与 MySQL 8 通用，与收藏分页同一模式）：
     * - 只查本人订阅（userId 由服务层取登录态）；
     * - 经 EXISTS 子查询 JOIN 图书表：图书已删除的失效行连接不到，自然不进列表与 total
     *   （服务层读取前还会 deleteStaleByUserId 清理残留）；
     * - q 已由服务层 trim + 小写 + escapeLike 转义并拼好 %pattern%：匹配书名或作者子串
     *   （大小写不敏感，转义符 '!' 防 %/_ 通配注入）；hasPattern 布尔开关避免对 null
     *   参数做 is null 类型推断；
     * - createdAt 倒序 + id 倒序稳定兜底，分页由 Pageable 交数据库 LIMIT/OFFSET，
     *   countQuery 与数据查询共用同一 WHERE，totalElements 为筛选后条数。
     */
    @Query(value = "select s from StockAlertSubscriptionEntity s where s.userId = :userId"
            + " and exists (select b.id from BookEntity b where b.id = s.bookId"
            + "   and (:hasPattern = false or lower(b.name) like :pattern escape '!'"
            + "     or lower(b.author) like :pattern escape '!'))"
            + " order by s.createdAt desc, s.id desc",
            countQuery = "select count(s) from StockAlertSubscriptionEntity s where s.userId = :userId"
                    + " and exists (select b.id from BookEntity b where b.id = s.bookId"
                    + "   and (:hasPattern = false or lower(b.name) like :pattern escape '!'"
                    + "     or lower(b.author) like :pattern escape '!'))")
    Page<StockAlertSubscriptionEntity> findPageByUserId(@Param("userId") String userId,
                                                        @Param("hasPattern") boolean hasPattern,
                                                        @Param("pattern") String pattern,
                                                        Pageable pageable);

    /** 后台删书同事务清理：删除该书的全部到货提醒订阅行（软引用无外键，不清会留孤儿行）。 */
    long deleteByBookId(String bookId);
}
