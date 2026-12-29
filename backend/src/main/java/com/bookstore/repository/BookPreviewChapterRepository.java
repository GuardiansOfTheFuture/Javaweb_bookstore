package com.bookstore.repository;

import com.bookstore.domain.BookPreviewChapterEntity;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BookPreviewChapterRepository extends JpaRepository<BookPreviewChapterEntity, String> {

    List<BookPreviewChapterEntity> findByBook_IdOrderByChapterNoAscIdAsc(String bookId);

    /** 批量取多本书的全部试读章节（一次 IN 查询，无逐本 N+1），供知识库按各书完整字数计算 10% 上限。 */
    List<BookPreviewChapterEntity> findByBook_IdInOrderByBook_IdAscChapterNoAscIdAsc(Collection<String> bookIds);

    Optional<BookPreviewChapterEntity> findByIdAndBook_Id(String id, String bookId);

    boolean existsByBook_IdAndChapterNo(String bookId, int chapterNo);

    boolean existsByBook_IdAndChapterNoAndIdNot(String bookId, int chapterNo, String id);

    void deleteByBook_Id(String bookId);

    /** 有公开试读内容（章节总字数 >=10，即 10% 上限 >=1）的去重图书 id 列表（一次聚合查询，无 N+1，与 hasPreview 口径一致）。 */
    @Query("select p.book.id from BookPreviewChapterEntity p group by p.book.id having sum(p.charCount) >= 10")
    List<String> findDistinctBookIds();

    @Query("select count(distinct p.book.id) from BookPreviewChapterEntity p")
    long countDistinctBookIds();

    /**
     * 试读候选预筛：按章标题或正文 LIKE 找候选图书 id（数据库层 Pageable 限制本书数上限）。
     * 注意：此处只用于圈定候选 bookId，真正打分与摘要只使用 BookPreviewCalculator
     * 截断后的上限内正文计算，绝不使用本查询匹配到的上限外原文做摘要。
     */
    @Query("select distinct p.book.id from BookPreviewChapterEntity p "
            + "where lower(p.title) like :pattern escape '!' or lower(p.content) like :pattern escape '!'")
    List<String> findCandidateBookIds(@Param("pattern") String lowerEscapedPattern, Pageable pageable);

    /**
     * 一次批量取出候选书的试读源行投影 [bookId(String), chapterNo(Integer), title(String), content(String)]，
     * 不触发懒加载 BookEntity，也不产生逐书查询（无 N+1）。调用方必须先经 BookPreviewCalculator 截断再检索。
     */
    @Query("select p.book.id, p.chapterNo, p.title, p.content from BookPreviewChapterEntity p "
            + "where p.book.id in :bookIds order by p.book.id asc, p.chapterNo asc, p.id asc")
    List<Object[]> findSourceRowsByBookIds(@Param("bookIds") Collection<String> bookIds);
}
