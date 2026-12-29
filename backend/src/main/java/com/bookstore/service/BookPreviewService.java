package com.bookstore.service;

import com.bookstore.common.BusinessException;
import com.bookstore.domain.BookEntity;
import com.bookstore.domain.BookPreviewChapterEntity;
import com.bookstore.dto.AdminPreviewChapterDto;
import com.bookstore.dto.BookPreviewDto;
import com.bookstore.dto.PreviewChapterRequest;
import com.bookstore.repository.BookPreviewChapterRepository;
import com.bookstore.repository.BookRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 图书试读业务服务：
 * - 公开试读只经 BookPreviewCalculator 按全书试读章节总字数的 10%（向下取整）截断，
 *   跨界章正文严格截断并标 truncated，后续章只回目录标题（content=""，readable=false）；
 * - 后台 CRUD 校验图书存在（404）、章序 >=1、同书章序唯一（409）、标题/正文非空与长度上限；
 * - 审计由 Controller 在事务方法成功返回后记录，失败分支不写审计。
 */
@Service
public class BookPreviewService {
    public static final int MAX_TITLE_LENGTH = 200;
    public static final int MAX_CONTENT_LENGTH = 20000;

    public record AdminWriteResult(String bookName, AdminPreviewChapterDto chapter) {}

    private final BookRepository bookRepository;
    private final BookPreviewChapterRepository previewRepository;
    private final Clock clock;

    public BookPreviewService(BookRepository bookRepository,
                              BookPreviewChapterRepository previewRepository,
                              Clock clock) {
        this.bookRepository = bookRepository;
        this.previewRepository = previewRepository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public BookPreviewDto getPublicPreview(String bookId) {
        BookEntity book = requireBook(bookId);
        List<BookPreviewChapterEntity> rows =
                previewRepository.findByBook_IdOrderByChapterNoAscIdAsc(book.getId());
        List<BookPreviewCalculator.SourceChapter> source = rows.stream()
                .map(r -> new BookPreviewCalculator.SourceChapter(r.getChapterNo(), r.getTitle(), r.getContent()))
                .toList();
        BookPreviewCalculator.Result result = BookPreviewCalculator.compute(source);
        List<BookPreviewDto.Chapter> chapters = result.chapters().stream()
                .map(c -> new BookPreviewDto.Chapter(c.chapterNo(), c.title(), c.content(),
                        c.charCount(), c.readable(), c.truncated()))
                .toList();
        return new BookPreviewDto(book.getId(), result.totalChapters(), result.totalChars(),
                result.previewLimitChars(), BookPreviewCalculator.PREVIEW_PERCENT,
                chapters, result.hasPreview());
    }

    /** 有可试读内容（章节数 >0 且按 10% 计算出的额度 >0）的图书 id 列表：供首页/列表「可试读」标签一次批量判断。 */
    @Transactional(readOnly = true)
    public List<String> listPreviewableBookIds() {
        List<String> ids = previewRepository.findDistinctBookIds();
        return ids.stream().sorted().toList();
    }

    @Transactional(readOnly = true)
    public List<AdminPreviewChapterDto> listAdminChapters(String bookId) {
        BookEntity book = requireBook(bookId);
        return previewRepository.findByBook_IdOrderByChapterNoAscIdAsc(book.getId()).stream()
                .map(AdminPreviewChapterDto::from)
                .toList();
    }

    @Transactional
    public AdminWriteResult createChapter(String bookId, PreviewChapterRequest request) {
        BookEntity book = requireBook(bookId);
        int chapterNo = requireValidChapterNo(request);
        String title = requireValidTitle(request.title());
        String content = requireValidContent(request.content());
        if (previewRepository.existsByBook_IdAndChapterNo(book.getId(), chapterNo)) {
            throw BusinessException.conflict("第 " + chapterNo + " 章试读章节已存在，请更换章序或直接编辑原章节");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        BookPreviewChapterEntity entity = new BookPreviewChapterEntity();
        entity.setId(UUID.randomUUID().toString());
        entity.setBook(book);
        entity.setChapterNo(chapterNo);
        entity.setTitle(title);
        entity.setContent(content);
        entity.setCharCount(content.length());
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        try {
            previewRepository.saveAndFlush(entity);
        } catch (DataIntegrityViolationException e) {
            throw BusinessException.conflict("第 " + chapterNo + " 章试读章节已存在，请更换章序或直接编辑原章节");
        }
        return new AdminWriteResult(book.getName(), AdminPreviewChapterDto.from(entity));
    }

    @Transactional
    public AdminWriteResult updateChapter(String bookId, String chapterId, PreviewChapterRequest request) {
        BookEntity book = requireBook(bookId);
        BookPreviewChapterEntity entity = previewRepository.findByIdAndBook_Id(chapterId, book.getId())
                .orElseThrow(() -> BusinessException.notFound("试读章节不存在或不属于这本书"));
        int chapterNo = requireValidChapterNo(request);
        String title = requireValidTitle(request.title());
        String content = requireValidContent(request.content());
        if (previewRepository.existsByBook_IdAndChapterNoAndIdNot(book.getId(), chapterNo, entity.getId())) {
            throw BusinessException.conflict("第 " + chapterNo + " 章试读章节已存在，请更换章序后再保存");
        }
        entity.setChapterNo(chapterNo);
        entity.setTitle(title);
        entity.setContent(content);
        entity.setCharCount(content.length());
        entity.setUpdatedAt(LocalDateTime.now(clock));
        try {
            previewRepository.saveAndFlush(entity);
        } catch (DataIntegrityViolationException e) {
            throw BusinessException.conflict("第 " + chapterNo + " 章试读章节已存在，请更换章序后再保存");
        }
        return new AdminWriteResult(book.getName(), AdminPreviewChapterDto.from(entity));
    }

    @Transactional
    public AdminWriteResult deleteChapter(String bookId, String chapterId) {
        BookEntity book = requireBook(bookId);
        BookPreviewChapterEntity entity = previewRepository.findByIdAndBook_Id(chapterId, book.getId())
                .orElseThrow(() -> BusinessException.notFound("试读章节不存在或不属于这本书"));
        AdminPreviewChapterDto snapshot = AdminPreviewChapterDto.from(entity);
        previewRepository.delete(entity);
        previewRepository.flush();
        return new AdminWriteResult(book.getName(), snapshot);
    }

    private BookEntity requireBook(String bookId) {
        String id = bookId == null ? "" : bookId.trim();
        return bookRepository.findById(id)
                .orElseThrow(() -> BusinessException.notFound("图书不存在或已下架"));
    }

    private int requireValidChapterNo(PreviewChapterRequest request) {
        if (request == null || request.chapterNo() == null || request.chapterNo() < 1) {
            throw BusinessException.badRequest("章序必须是大于等于 1 的整数");
        }
        return request.chapterNo();
    }

    private String requireValidTitle(String rawTitle) {
        String title = rawTitle == null ? "" : rawTitle.trim();
        if (title.isEmpty()) {
            throw BusinessException.badRequest("请输入章节标题");
        }
        if (title.length() > MAX_TITLE_LENGTH) {
            throw BusinessException.badRequest("章节标题不能超过 " + MAX_TITLE_LENGTH + " 个字");
        }
        return title;
    }

    private String requireValidContent(String rawContent) {
        String content = rawContent == null ? "" : rawContent.trim();
        if (content.isEmpty()) {
            throw BusinessException.badRequest("请输入章节正文");
        }
        if (content.length() > MAX_CONTENT_LENGTH) {
            throw BusinessException.badRequest("章节正文不能超过 " + MAX_CONTENT_LENGTH + " 个字");
        }
        return content;
    }
}
