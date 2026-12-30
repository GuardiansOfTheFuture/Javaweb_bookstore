package com.bookstore.repository;

import com.bookstore.domain.UserFavoriteEntity;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserFavoriteRepository extends JpaRepository<UserFavoriteEntity, String> {
    /** 本人收藏行，按收藏时间倒序（同一毫秒内用 id 兜底保证顺序稳定）。 */
    List<UserFavoriteEntity> findByUserIdOrderByCreatedAtDescIdDesc(String userId);

    /** 幂等收藏/取消收藏的定位查询，目标用户只从登录会话取。 */
    Optional<UserFavoriteEntity> findByUserIdAndBookId(String userId, String bookId);

    /**
     * 清理本人失效收藏行（图书已被后台删除，软引用无外键）：读取列表/ids 前先删残留，
     * 与旧全量列表「过滤并顺带清理」口径一致，不返回幽灵书、不 500。
     */
    @Modifying
    @Query("delete from UserFavoriteEntity f where f.userId = :userId"
            + " and not exists (select b.id from BookEntity b where b.id = f.bookId)")
    int deleteStaleByUserId(@Param("userId") String userId);

    /**
     * 「我的收藏」服务端分页 + 关键词搜索（JPQL，H2 与 MySQL 8 通用）：
     * - 只查本人收藏（userId 由服务层取登录态）；
     * - 经 EXISTS 子查询 JOIN 图书表：图书已删除的失效行连接不到，自然不进列表与 total
     *   （服务层读取前还会 deleteStaleByUserId 清理残留）；
     * - q 已由服务层 trim + 小写 + escapeLike 转义并拼好 %pattern%：匹配书名或作者子串
     *   （大小写不敏感，转义符 '!' 防 %/_ 通配注入）；hasPattern 布尔开关避免对 null
     *   参数做 is null 类型推断；
     * - createdAt 倒序 + id 倒序稳定兜底，分页由 Pageable 交数据库 LIMIT/OFFSET，
     *   countQuery 与数据查询共用同一 WHERE，totalElements 为筛选后条数。
     */
    @Query(value = "select f from UserFavoriteEntity f where f.userId = :userId"
            + " and exists (select b.id from BookEntity b where b.id = f.bookId"
            + "   and (:hasPattern = false or lower(b.name) like :pattern escape '!'"
            + "     or lower(b.author) like :pattern escape '!'))"
            + " order by f.createdAt desc, f.id desc",
            countQuery = "select count(f) from UserFavoriteEntity f where f.userId = :userId"
                    + " and exists (select b.id from BookEntity b where b.id = f.bookId"
                    + "   and (:hasPattern = false or lower(b.name) like :pattern escape '!'"
                    + "     or lower(b.author) like :pattern escape '!'))")
    Page<UserFavoriteEntity> findPageByUserId(@Param("userId") String userId,
                                              @Param("hasPattern") boolean hasPattern,
                                              @Param("pattern") String pattern,
                                              Pageable pageable);

    /**
     * 本人全部已收藏 bookId（轻量 ids 接口，供前端判断收藏按钮状态）：
     * 同样经 EXISTS 排除失效行，排序与列表一致（收藏时间倒序）。
     */
    @Query("select f.bookId from UserFavoriteEntity f where f.userId = :userId"
            + " and exists (select b.id from BookEntity b where b.id = f.bookId)"
            + " order by f.createdAt desc, f.id desc")
    List<String> findBookIdsByUserId(@Param("userId") String userId);

    /** 后台删书同事务清理：删除所有用户对该书的收藏行（软引用无外键，不清会留孤儿行）。 */
    long deleteByBookId(String bookId);

    /**
     * 收藏了该书的全部用户 id（distinct 防历史重复收藏行导致重复通知，只查 user_id 一列）：
     * 后台单本改价调低时给收藏者发降价通知用。
     */
    @Query("select distinct f.userId from UserFavoriteEntity f where f.bookId = :bookId")
    List<String> findDistinctUserIdsByBookId(@Param("bookId") String bookId);
}
