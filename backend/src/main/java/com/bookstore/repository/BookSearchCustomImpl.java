package com.bookstore.repository;

import com.bookstore.domain.BookEntity;
import com.bookstore.dto.BookQuery;
import com.bookstore.dto.BookSort;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

/**
 * 列表排序 / 筛选的数据库层实现（H2 与 MySQL 8 通用的原生 SQL）。
 *
 * <p>一次查询里：book 左连接「按 book_id 聚合的 book_review 子查询」，WHERE 拼装
 * 分类 / 关键词 / 仅看有货 / 价格区间，ORDER BY 用白名单常量选次序，最后由
 * setFirstResult/setMaxResults 交给数据库 LIMIT/OFFSET —— 先排序再分页，不把全表拉进内存。
 * COUNT(*) 用同一份 WHERE 得到真实 total；筛选条件不依赖评价行，所以 count 不需要 JOIN。
 *
 * <p>无评价图书的 avg_rating / review_count 为 NULL，两种排序都用
 * {@code case when ... is null then 1 else 0 end} 把它们排在有评价之后（等价于 NULLS LAST，
 * 但不依赖 MySQL 不支持的 NULLS LAST 语法），再用书名 + id 做稳定次序避免翻页抖动。
 * 本页实体的真实评分汇总仍由 CatalogService.toDtos 一次 GROUP BY 批量回填，无 N+1。
 */
@Repository
public class BookSearchCustomImpl implements BookSearchCustom {

    /** 每个 book_id 至多一行，LEFT JOIN 不会放大结果集。 */
    private static final String REVIEW_AGGREGATE =
            " left join (select r.book_id as book_id, avg(r.rating) as avg_rating, "
                    + "count(*) as review_count from book_review r group by r.book_id) rs "
                    + "on rs.book_id = b.id";

    @PersistenceContext
    private EntityManager em;

    @Override
    public Page<BookEntity> search(BookQuery query, Pageable pageable) {
        StringBuilder where = new StringBuilder(" where 1=1");
        if (hasText(query.categoryId())) {
            where.append(" and b.category_id = :categoryId");
        }
        if (hasText(query.q())) {
            where.append(" and (lower(b.name) like :pattern escape '!'")
                    .append(" or lower(b.author) like :pattern escape '!'")
                    .append(" or lower(b.description) like :pattern escape '!')");
        }
        if (query.inStockOnly()) {
            // NULL（未知）与 0（缺货）都不满足 >0，口径与库存徽标一致。
            where.append(" and b.stock > 0");
        }
        if (query.lowStockOnly()) {
            // 低库存：库存未知（NULL）明确排除，只留非 null 且 <= 命名常量的库存。
            where.append(" and b.stock is not null and b.stock <= :lowStockThreshold");
        }
        if (query.minPrice() != null) {
            where.append(" and b.price >= :minPrice");
        }
        if (query.maxPrice() != null) {
            where.append(" and b.price <= :maxPrice");
        }

        Query data = em.createNativeQuery(
                "select b.* from book b" + REVIEW_AGGREGATE + where + orderBy(query.sort()),
                BookEntity.class);
        bind(data, query);
        data.setFirstResult((int) pageable.getOffset());
        data.setMaxResults(pageable.getPageSize());
        @SuppressWarnings("unchecked")
        List<BookEntity> content = data.getResultList();

        Query count = em.createNativeQuery("select count(*) from book b" + where);
        bind(count, query);
        long total = ((Number) count.getSingleResult()).longValue();
        return new PageImpl<>(content, pageable, total);
    }

    /** 只绑定实际出现的命名参数；SQL 片段全是白名单常量，用户输入只走参数绑定。 */
    private void bind(Query sql, BookQuery query) {
        if (hasText(query.categoryId())) {
            sql.setParameter("categoryId", query.categoryId().trim());
        }
        if (hasText(query.q())) {
            sql.setParameter("pattern", "%" + escapeLike(query.q().trim().toLowerCase()) + "%");
        }
        if (query.minPrice() != null) {
            sql.setParameter("minPrice", query.minPrice());
        }
        if (query.maxPrice() != null) {
            sql.setParameter("maxPrice", query.maxPrice());
        }
        if (query.lowStockOnly()) {
            sql.setParameter("lowStockThreshold", BookQuery.LOW_STOCK_THRESHOLD);
        }
    }

    /** 排序片段是枚举白名单常量，绝不拼接用户输入。 */
    private String orderBy(BookSort sort) {
        return switch (sort) {
            case NAME -> " order by b.name asc, b.id asc";
            case PRICE_ASC -> " order by b.price asc, b.name asc, b.id asc";
            case PRICE_DESC -> " order by b.price desc, b.name asc, b.id asc";
            case RATING_DESC -> " order by case when rs.avg_rating is null then 1 else 0 end asc, "
                    + "rs.avg_rating desc, b.name asc, b.id asc";
            case REVIEW_COUNT_DESC -> " order by case when rs.review_count is null then 1 else 0 end asc, "
                    + "rs.review_count desc, b.name asc, b.id asc";
        };
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    /** Escape LIKE wildcards so user input is matched literally (与旧 Specification 口径一致)。 */
    private String escapeLike(String value) {
        return value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }
}
