package com.bookstore.repository;

import com.bookstore.domain.BookEntity;
import com.bookstore.dto.BookQuery;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * 书目列表的自定义查询片段：排序 / 筛选 / 分页全部在一条 SQL 里由数据库完成。
 * 实现见 BookSearchCustomImpl（LEFT JOIN 聚合子查询 + ORDER BY + LIMIT/OFFSET）。
 */
public interface BookSearchCustom {
    Page<BookEntity> search(BookQuery query, Pageable pageable);
}
