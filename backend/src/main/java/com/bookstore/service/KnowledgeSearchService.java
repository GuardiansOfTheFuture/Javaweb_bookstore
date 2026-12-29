package com.bookstore.service;

import com.bookstore.domain.BookEntity;
import com.bookstore.dto.KbSearchResponse;
import com.bookstore.dto.KbSearchResponse.BookHit;
import com.bookstore.dto.KbSearchResponse.FaqHit;
import com.bookstore.dto.KbSearchResponse.PreviewHit;
import com.bookstore.repository.BookPreviewChapterRepository;
import com.bookstore.repository.BookRepository;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

/**
 * Retrieval over live book rows + enabled faq rows + public 10% book preview chapters.
 *
 * <p>试读检索防泄露口径：SQL LIKE 只用来预筛候选 bookId；真正打分与摘要只针对
 * {@link BookPreviewCalculator#compute(List)} 产出的公开安全章节进行（跨界章只取截断后正文，
 * 锁定章 content 为空串、仅匹配公开目录标题）。候选书与书名均批量一次查询，无 N+1。
 */
@Service
public class KnowledgeSearchService {
    public static final int MAX_QUERY_LENGTH = 100;
    public static final int DEFAULT_LIMIT = 5;
    public static final int MAX_LIMIT = 20;
    private static final int SNIPPET_LENGTH = 80;
    private static final int PREVIEW_CANDIDATE_BOOK_LIMIT = 30;
    private static final String PREVIEW_SOURCE = "preview";

    private final BookRepository bookRepository;
    private final KnowledgeBase knowledgeBase;
    private final BookPreviewChapterRepository previewRepository;

    /** 兼容只测书目与 FAQ 的纯单元测试构造器（不检索试读章节）。 */
    public KnowledgeSearchService(BookRepository bookRepository, KnowledgeBase knowledgeBase) {
        this(bookRepository, knowledgeBase, null);
    }

    @Autowired
    public KnowledgeSearchService(BookRepository bookRepository,
                                  KnowledgeBase knowledgeBase,
                                  BookPreviewChapterRepository previewRepository) {
        this.bookRepository = bookRepository;
        this.knowledgeBase = knowledgeBase;
        this.previewRepository = previewRepository;
    }

    public KbSearchResponse search(String query, int limit) {
        String normalized = normalizeQuery(query);
        int effectiveLimit = clampLimit(limit);
        List<String> terms = splitTerms(normalized);
        List<BookHit> books = searchBooks(terms, effectiveLimit);
        List<FaqHit> faqs = knowledgeBase.searchFaqs(terms, effectiveLimit);
        List<PreviewHit> previews = searchPreviews(terms, effectiveLimit);

        String message;
        if (books.isEmpty() && faqs.isEmpty() && previews.isEmpty()) {
            message = "没有找到和「" + normalized + "」相关的内容，可以换个书名、作者或关键词再试试。";
        } else if (previews.isEmpty()) {
            // 保持原有文案逐字不变，兼容既有测试与调用方。
            message = "找到 " + books.size() + " 本相关图书、" + faqs.size() + " 条常见问题。";
        } else {
            message = "找到 " + books.size() + " 本相关图书、" + faqs.size()
                    + " 条常见问题、" + previews.size() + " 处试读章节（可免费试读前10%）。";
        }
        return new KbSearchResponse(normalized, message, books, faqs, previews);
    }

    private List<BookHit> searchBooks(List<String> terms, int limit) {
        Map<String, BookEntity> candidates = new LinkedHashMap<>();
        for (String term : terms) {
            String pattern = "%" + escapeLike(term.toLowerCase()) + "%";
            Specification<BookEntity> spec = (root, q, cb) -> cb.or(
                    cb.like(cb.lower(root.get("name")), pattern, '!'),
                    cb.like(cb.lower(root.get("author")), pattern, '!'),
                    cb.like(cb.lower(root.get("description")), pattern, '!'));
            for (BookEntity book : bookRepository.findAll(spec, PageRequest.of(0, MAX_LIMIT))) {
                candidates.putIfAbsent(book.getId(), book);
            }
        }
        return candidates.values().stream()
                .map(book -> {
                    int score = scoreBook(book, terms);
                    return score > 0 ? new BookHit(book.getId(), book.getName(), book.getAuthor(),
                            book.getPrice(), book.getStock(), snippet(book.getDescription()), score) : null;
                })
                .filter(hit -> hit != null)
                .sorted(Comparator.comparingInt(BookHit::score).reversed()
                        .thenComparing(hit -> hit.id() == null ? "" : hit.id()))
                .limit(limit)
                .toList();
    }

    /**
     * 在公开试读范围内检索：标题命中 +4/词，上限内正文命中 +2/词。
     * 锁定章 content=""，即使标题命中也只会产生空 snippet，不可能带出上限外正文。
     */
    private List<PreviewHit> searchPreviews(List<String> terms, int limit) {
        if (previewRepository == null) {
            return List.of();
        }
        Set<String> candidateIds = new LinkedHashSet<>();
        for (String term : terms) {
            if (term.isBlank() || candidateIds.size() >= PREVIEW_CANDIDATE_BOOK_LIMIT) {
                continue;
            }
            String pattern = "%" + escapeLike(term.toLowerCase(Locale.ROOT)) + "%";
            List<String> found = previewRepository.findCandidateBookIds(
                    pattern, PageRequest.of(0, PREVIEW_CANDIDATE_BOOK_LIMIT));
            if (found != null) {
                for (String id : found) {
                    if (id != null && !id.isBlank() && candidateIds.size() < PREVIEW_CANDIDATE_BOOK_LIMIT) {
                        candidateIds.add(id);
                    }
                }
            }
        }
        if (candidateIds.isEmpty()) {
            return List.of();
        }

        // 一次 IN 查询取候选书全部试读源行（含目录行），随后每本书在内存中算一次完整 10% 额度。
        Map<String, List<BookPreviewCalculator.SourceChapter>> sourcesByBook = new LinkedHashMap<>();
        for (Object[] row : previewRepository.findSourceRowsByBookIds(candidateIds)) {
            if (row == null || row.length < 4 || !(row[0] instanceof String bookId)
                    || !(row[1] instanceof Number chapterNo)) {
                continue;
            }
            String title = row[2] == null ? "" : row[2].toString();
            String content = row[3] == null ? "" : row[3].toString();
            sourcesByBook.computeIfAbsent(bookId, k -> new ArrayList<>())
                    .add(new BookPreviewCalculator.SourceChapter(chapterNo.intValue(), title, content));
        }
        if (sourcesByBook.isEmpty()) {
            return List.of();
        }

        // 一次批量查书名，避免逐条访问懒加载 book 关联。
        Map<String, BookEntity> booksById = bookRepository.findAllById(sourcesByBook.keySet()).stream()
                .collect(Collectors.toMap(BookEntity::getId, Function.identity(), (a, b) -> a));

        List<PreviewHit> hits = new ArrayList<>();
        for (Map.Entry<String, List<BookPreviewCalculator.SourceChapter>> entry : sourcesByBook.entrySet()) {
            String bookId = entry.getKey();
            BookEntity book = booksById.get(bookId);
            if (book == null) {
                continue;
            }
            BookPreviewCalculator.Result preview = BookPreviewCalculator.compute(entry.getValue());
            if (!preview.hasPreview()) {
                continue;
            }
            for (BookPreviewCalculator.ComputedChapter ch : preview.chapters()) {
                int score = 0;
                for (String term : terms) {
                    if (contains(ch.title(), term)) score += 4;
                    // ch.content() 已经是 10% 上限内的安全正文（锁定章为 ""），绝不读原始未截断正文。
                    if (contains(ch.content(), term)) score += 2;
                }
                if (score > 0) {
                    hits.add(new PreviewHit(PREVIEW_SOURCE, bookId, book.getName(), ch.chapterNo(),
                            ch.title(), safeSnippet(ch.content(), terms),
                            BookPreviewCalculator.PREVIEW_PERCENT, score));
                }
            }
        }
        return hits.stream()
                .sorted(Comparator.comparingInt(PreviewHit::score).reversed()
                        .thenComparing(PreviewHit::bookId)
                        .thenComparingInt(PreviewHit::chapterNo))
                .limit(limit)
                .toList();
    }

    /** 只从上限内安全正文截取摘要：绝不把锁定章正文或跨界章未公开尾部带进 snippet。 */
    private String safeSnippet(String visibleContent, List<String> terms) {
        if (visibleContent == null || visibleContent.isBlank()) {
            return "";
        }
        String trimmed = visibleContent.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        int hitIndex = -1;
        for (String term : terms) {
            if (!term.isEmpty()) {
                int idx = lower.indexOf(term.toLowerCase(Locale.ROOT));
                if (idx >= 0 && (hitIndex < 0 || idx < hitIndex)) {
                    hitIndex = idx;
                }
            }
        }
        if (hitIndex < 0 || hitIndex <= 20) {
            return snippet(trimmed);
        }
        int start = Math.max(0, hitIndex - 20);
        String window = trimmed.substring(start);
        return (start > 0 ? "…" : "") + snippet(window);
    }

    private int scoreBook(BookEntity book, List<String> terms) {
        int score = 0;
        for (String term : terms) {
            if (contains(book.getName(), term)) score += 3;
            if (contains(book.getAuthor(), term)) score += 2;
            if (contains(book.getDescription(), term)) score += 1;
        }
        return score;
    }

    private boolean contains(String text, String term) {
        return text != null && term != null && !term.isEmpty()
                && text.toLowerCase().contains(term.toLowerCase());
    }

    private String snippet(String description) {
        if (description == null) return "";
        String trimmed = description.trim();
        return trimmed.length() <= SNIPPET_LENGTH
                ? trimmed : trimmed.substring(0, SNIPPET_LENGTH) + "…";
    }

    private String normalizeQuery(String query) {
        if (query == null || query.trim().isEmpty()) {
            throw new IllegalArgumentException("查询内容不能为空，请输入书名、作者或问题。");
        }
        String normalized = query.trim().replaceAll("\\s+", " ");
        if (normalized.length() > MAX_QUERY_LENGTH) {
            throw new IllegalArgumentException(
                    "查询内容太长了，请控制在 " + MAX_QUERY_LENGTH + " 个字以内。");
        }
        return normalized;
    }

    private int clampLimit(int limit) {
        if (limit <= 0) return DEFAULT_LIMIT;
        return Math.min(limit, MAX_LIMIT);
    }

    static List<String> splitTerms(String query) {
        List<String> terms = new ArrayList<>();
        for (String part : query.split("[\\s,，。;；:：、/\\\\|]+")) {
            String term = part.trim();
            if (!term.isEmpty() && !terms.contains(term)) {
                terms.add(term);
            }
        }
        if (terms.isEmpty()) terms.add(query);
        return terms;
    }

    private String escapeLike(String value) {
        return value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }
}
