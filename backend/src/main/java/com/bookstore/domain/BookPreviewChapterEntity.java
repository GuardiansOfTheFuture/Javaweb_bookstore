package com.bookstore.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDateTime;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/**
 * 图书试读章节（第 16 张表 book_preview_chapter）。
 *
 * <p>book_id 为真实外键指向 book.id（H2 create-drop 由本关联注解生成，生产由
 * sql/bookstore.sql / sql/migration-2026-12-29-book-preview.sql 建外键），
 * 并声明 ON DELETE CASCADE：试读章节是图书的从属内容，删书时级联清理试读行，
 * 不阻塞后台删书也不产生孤儿试读数据。唯一约束 (book_id, chapter_no) 保证同书章序唯一。
 * char_count 落库冗余正文长度，写入时恒等于 content.length()，便于统计与核对。</p>
 */
@Entity
@Table(name = "book_preview_chapter",
        uniqueConstraints = @UniqueConstraint(name = "book_preview_chapter_book_no_UQ",
                columnNames = {"book_id", "chapter_no"}))
public class BookPreviewChapterEntity {
    @Id
    @Column(name = "id", length = 40, nullable = false)
    private String id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "book_id", nullable = false,
            foreignKey = @ForeignKey(name = "book_preview_chapter_book_FK"))
    @OnDelete(action = OnDeleteAction.CASCADE)
    private BookEntity book;

    @Column(name = "chapter_no", nullable = false)
    private int chapterNo;

    @Column(name = "title", length = 200, nullable = false)
    private String title;

    /** 正文允许最多 20000 字；生产 MySQL DDL 用 mediumtext 存放。 */
    @Column(name = "content", nullable = false, length = 20000)
    private String content;

    @Column(name = "char_count", nullable = false)
    private int charCount;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public BookEntity getBook() { return book; }
    public void setBook(BookEntity book) { this.book = book; }
    public String getBookId() { return book == null ? null : book.getId(); }
    public int getChapterNo() { return chapterNo; }
    public void setChapterNo(int chapterNo) { this.chapterNo = chapterNo; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public int getCharCount() { return charCount; }
    public void setCharCount(int charCount) { this.charCount = charCount; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
