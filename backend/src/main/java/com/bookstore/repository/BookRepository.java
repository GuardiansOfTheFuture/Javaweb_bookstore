package com.bookstore.repository;

import com.bookstore.domain.BookEntity;
import com.bookstore.domain.CategoryEntity;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BookRepository extends JpaRepository<BookEntity, String>,
        JpaSpecificationExecutor<BookEntity>, BookSearchCustom {
    Optional<BookEntity> findByName(String name);

    /** 批量导入预查重：一次查出候选书名中库中已存在的行，避免逐行 N 次查询。 */
    List<BookEntity> findByNameIn(Collection<String> names);

    /**
     * 原子条件扣减（并发防超卖）：仅当 stock >= qty 时扣减并返回 1，否则返回 0。
     * 由调用方保证 stock 非 null（null 表示库存未知，不拦截也不扣减）；
     * 单条 UPDATE ... WHERE stock >= qty 依赖数据库行锁串行化，无需悲观锁。
     */
    @Modifying(flushAutomatically = true)
    @Query("update BookEntity b set b.stock = b.stock - :qty "
            + "where b.id = :bookId and b.stock >= :qty")
    int deductStockIfSufficient(@Param("bookId") String bookId, @Param("qty") int qty);

    /**
     * 原子回补库存（取消订单同事务内调用）：book 存在且 stock 非 null 才累加；
     * stock IS NULL（库存未知）或图书行不存在时匹配 0 行、原样不动，不报错。
     */
    @Modifying(flushAutomatically = true)
    @Query("update BookEntity b set b.stock = b.stock + :qty "
            + "where b.id = :bookId and b.stock is not null")
    int restoreStock(@Param("bookId") String bookId, @Param("qty") int qty);

    /**
     * 后台一键补货：原子累加库存（stock 非 null 才累加，库存未知不编造成 0 再加）。
     * 与 restoreStock 语义一致，但 clearAutomatically 清一级缓存，确保紧随其后的重读拿到最新库存。
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update BookEntity b set b.stock = b.stock + :qty "
            + "where b.id = :bookId and b.stock is not null")
    int increaseStockIfKnown(@Param("bookId") String bookId, @Param("qty") int qty);

    /** 预警全量总数（stock 非 null 且 <= threshold）：统计卡口径，不受 q/分页影响。 */
    long countByStockIsNotNullAndStockLessThanEqual(int threshold);

    /**
     * 低库存预警服务端分页 + 关键词搜索（JPQL，H2 与 MySQL 8 通用，与 FAQ/地址簿分页同一模式）：
     * 仅 stock 非 null 且 <= threshold；pattern 已由服务层 trim + 小写 + escapeLike 转义并拼好
     * %pattern%，匹配书名/作者/分类名（分类可空 coalesce 兜底）子串，转义符 '!' 防 %/_ 通配注入；
     * 排序 stock/name/id 升序与旧全量一致，countQuery 与数据查询共用同一 WHERE，
     * Page 总数为 q 命中数（filteredTotal）。
     */
    @Query(value = "select b from BookEntity b left join b.category c"
            + " where b.stock is not null and b.stock <= :threshold"
            + " and (:hasPattern = false"
            + "   or lower(b.name) like :pattern escape '!'"
            + "   or lower(b.author) like :pattern escape '!'"
            + "   or lower(coalesce(c.name, '')) like :pattern escape '!')"
            + " order by b.stock asc, b.name asc, b.id asc",
            countQuery = "select count(b) from BookEntity b left join b.category c"
                    + " where b.stock is not null and b.stock <= :threshold"
                    + " and (:hasPattern = false"
                    + "   or lower(b.name) like :pattern escape '!'"
                    + "   or lower(b.author) like :pattern escape '!'"
                    + "   or lower(coalesce(c.name, '')) like :pattern escape '!')")
    Page<BookEntity> findLowStockPage(@Param("threshold") int threshold,
                                      @Param("hasPattern") boolean hasPattern,
                                      @Param("pattern") String pattern,
                                      Pageable pageable);

    /** 库存未知（stock = null）的图书数量：单独统计提示，不计入预警。 */
    long countByStockIsNull();

    /** 指定库存值的图书数量（如 stock=0 缺货数，SQL 等值条件自然排除 NULL）。 */
    long countByStock(Integer stock);

    /** 库存区间计数（如 0 < stock <= 5 的低库存数）。 */
    long countByStockGreaterThanAndStockLessThanEqual(Integer lowerExclusive, Integer upperInclusive);

    /** 相关推荐候选池：同作者（排除自身），按书名/id 稳定排序，Pageable 在数据库层限制条数。 */
    List<BookEntity> findByAuthorAndIdNotOrderByNameAscIdAsc(String author, String id, Pageable pageable);

    /** 相关推荐候选池：同分类（排除自身），按书名/id 稳定排序，Pageable 在数据库层限制条数。 */
    List<BookEntity> findByCategory_IdAndIdNotOrderByNameAscIdAsc(String categoryId, String id, Pageable pageable);

    /** 分类图书数一次 GROUP BY 聚合：每行 [categoryId(String), count(Long)]；category_id 为 NULL 的图书不计入。 */
    @Query("select b.category.id, count(b.id) from BookEntity b "
            + "where b.category is not null group by b.category.id")
    List<Object[]> countGroupByCategory();

    /** 指定分类的真实图书本数（category_id 等值匹配，与上面聚合按 category.id 分组的口径一致）。 */
    long countByCategory_Id(String categoryId);

    /**
     * 分类合并批量迁移：单条 UPDATE 把源分类全部图书的 category 改为目标分类实体（绝不置空、绝不删书），
     * 返回受影响行数即本次迁移本数。movedCount 直接取 UPDATE 影响行数，无需迁移前后各 count 一次。
     * flushAutomatically 先刷未落库变更；clearAutomatically 清空一级缓存，
     * 防止迁移前已缓存的 BookEntity.category 旧引用残留（数据库行锁仍由当前事务持有，不受清缓存影响）。
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update BookEntity b set b.category = :target where b.category.id = :sourceId")
    int moveBooksToCategory(@Param("sourceId") String sourceId, @Param("target") CategoryEntity target);

    /** AI 聊天知识库零命中推荐候选：真实 book 行，有库存（stock > 0）优先，再按 id 升序，数据库层截断至多 3 本。 */
    @Query("select b from BookEntity b order by case when b.stock is not null and b.stock > 0 then 0 else 1 end asc, b.id asc")
    List<BookEntity> findChatRecommendCandidates(Pageable pageable);

    /**
     * 搜索联想：仅匹配书名或作者（lower + like，模式参数已用 escapeLike 转义并以 '!' 为转义符），
     * 排序与条数上限都在数据库层完成：书名前缀命中 &gt; 书名包含命中 &gt; 仅作者命中，同档按书名/id 升序。
     */
    @Query("select b from BookEntity b left join fetch b.category "
            + "where (lower(b.name) like :containsPattern escape '!' "
            + "or lower(b.author) like :containsPattern escape '!') "
            + "order by case when lower(b.name) like :prefixPattern escape '!' then 0 "
            + "when lower(b.name) like :containsPattern escape '!' then 1 else 2 end, b.name asc, b.id asc")
    List<BookEntity> suggestByKeyword(@Param("containsPattern") String containsPattern,
                                      @Param("prefixPattern") String prefixPattern,
                                      Pageable pageable);

    /**
     * 相关推荐补齐候选池（排除自身）：数据库 LEFT JOIN 聚合后按真实平均分降序（无评价在后）、
     * 评价数降序、书名/id 升序预排序并分页截断，避免全表拉回内存。不用 NULLS LAST 关键字以兼容 MySQL 8。
     */
    @Query(value = """
            select b.* from book b
            left join book_review r on r.book_id = b.id
            where b.id <> :bookId
            group by b.id, b.name, b.author, b.price, b.image, b.description, b.category_id, b.stock
            order by case when avg(r.rating) is null then 1 else 0 end asc,
                     avg(r.rating) desc, count(r.id) desc, b.name asc, b.id asc
            """, nativeQuery = true)
    List<BookEntity> findRelatedPopularPool(@Param("bookId") String bookId, Pageable pageable);
}
