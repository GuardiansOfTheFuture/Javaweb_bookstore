package com.bookstore.service;

import com.bookstore.domain.BookEntity;
import com.bookstore.dto.KbSearchResponse;
import com.bookstore.dto.KbSearchResponse.BookHit;
import com.bookstore.dto.KbSearchResponse.FaqHit;
import com.bookstore.repository.BookRepository;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

/** Port of legacy ai.KnowledgeSearchService: retrieval over live book rows + enabled faq rows. */
@Service
public class KnowledgeSearchService {
    public static final int MAX_QUERY_LENGTH = 100;
    public static final int DEFAULT_LIMIT = 5;
    public static final int MAX_LIMIT = 20;
    private static final int SNIPPET_LENGTH = 80;

    private final BookRepository bookRepository;
    private final KnowledgeBase knowledgeBase;

    public KnowledgeSearchService(BookRepository bookRepository, KnowledgeBase knowledgeBase) {
        this.bookRepository = bookRepository;
        this.knowledgeBase = knowledgeBase;
    }

    public KbSearchResponse search(String query, int limit) {
        String normalized = normalizeQuery(query);
        int effectiveLimit = clampLimit(limit);
        List<String> terms = splitTerms(normalized);
        List<BookHit> books = searchBooks(terms, effectiveLimit);
        List<FaqHit> faqs = knowledgeBase.searchFaqs(terms, effectiveLimit);
        String message = books.isEmpty() && faqs.isEmpty()
                ? "没有找到和「" + normalized + "」相关的内容，可以换个书名、作者或关键词再试试。"
                : "找到 " + books.size() + " 本相关图书、" + faqs.size() + " 条常见问题。";
        return new KbSearchResponse(normalized, message, books, faqs);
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
