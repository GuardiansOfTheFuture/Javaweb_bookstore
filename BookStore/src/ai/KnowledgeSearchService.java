package ai;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import dao.BookDao;
import domain.Book;

/**
 * Retrieval layer of the AI assistant (step 1: knowledge base data +
 * search API). Given a user question or keywords it returns the
 * relevant books (live from the book table) and FAQ entries as a
 * structured {@link KbSearchResult}. Step 2 will hand these hits to
 * a large model as grounding context; this class itself calls no
 * model and needs no API key.
 *
 * Validation contract:
 * - null/blank query, or query longer than {@link #MAX_QUERY_LENGTH},
 *   raises IllegalArgumentException with a human-readable message
 *   (the servlet turns it into HTTP 400).
 * - limit is clamped to [1, {@link #MAX_LIMIT}]; non-positive means
 *   {@link #DEFAULT_LIMIT}.
 * - No match is not an error: empty lists plus a fallback message.
 */
public class KnowledgeSearchService {

    public static final int MAX_QUERY_LENGTH = 100;
    public static final int DEFAULT_LIMIT = 5;
    public static final int MAX_LIMIT = 20;
    private static final int SNIPPET_LENGTH = 80;

    private final BookDao bookDao;
    private final KnowledgeBase knowledgeBase;

    public KnowledgeSearchService(BookDao bookDao) {
        this(bookDao, new KnowledgeBase());
    }

    public KnowledgeSearchService(BookDao bookDao, KnowledgeBase knowledgeBase) {
        if (bookDao == null) {
            throw new IllegalArgumentException("bookDao must not be null");
        }
        this.bookDao = bookDao;
        this.knowledgeBase = knowledgeBase;
    }

    public KbSearchResult search(String query, int limit) {
        String normalized = normalizeQuery(query);
        int effectiveLimit = clampLimit(limit);
        List<String> terms = splitTerms(normalized);

        List<KbSearchResult.BookHit> books = searchBooks(terms, effectiveLimit);
        List<KbSearchResult.FaqHit> faqs =
            knowledgeBase.searchFaqs(terms, effectiveLimit);

        String message;
        if (books.isEmpty() && faqs.isEmpty()) {
            message = "\u6ca1\u6709\u627e\u5230\u548c\u300c" + normalized + "\u300d\u76f8\u5173\u7684\u5185\u5bb9\uff0c"
                + "\u53ef\u4ee5\u6362\u4e2a\u4e66\u540d\u3001\u4f5c\u8005\u6216\u5173\u952e\u8bcd\u518d\u8bd5\u8bd5\u3002";
        } else {
            message = "\u627e\u5230 " + books.size() + " \u672c\u76f8\u5173\u56fe\u4e66\u3001"
                + faqs.size() + " \u6761\u5e38\u89c1\u95ee\u9898\u3002";
        }
        return new KbSearchResult(normalized, books, faqs, message);
    }

    private List<KbSearchResult.BookHit> searchBooks(List<String> terms, int limit) {
        // One DAO lookup per term, merged and de-duplicated by book id,
        // then re-ranked here so ranking rules stay unit-testable
        // without a database.
        Map<String, Book> candidates = new LinkedHashMap<String, Book>();
        for (String term : terms) {
            List<Book> found = bookDao.searchByKeyword(term, MAX_LIMIT);
            if (found == null) {
                continue;
            }
            for (Book book : found) {
                if (book != null && book.getId() != null
                        && !candidates.containsKey(book.getId())) {
                    candidates.put(book.getId(), book);
                }
            }
        }

        List<KbSearchResult.BookHit> hits = new ArrayList<KbSearchResult.BookHit>();
        for (Book book : candidates.values()) {
            int score = scoreBook(book, terms);
            if (score <= 0) {
                continue;
            }
            hits.add(new KbSearchResult.BookHit(
                book.getId(), book.getName(), book.getAuthor(), book.getPrice(),
                null, // stock: book table has no stock column yet
                snippet(book.getDescription()), score));
        }
        Collections.sort(hits, new Comparator<KbSearchResult.BookHit>() {
            public int compare(KbSearchResult.BookHit a, KbSearchResult.BookHit b) {
                if (b.getScore() != a.getScore()) {
                    return b.getScore() - a.getScore();
                }
                String an = a.getName() == null ? "" : a.getName();
                String bn = b.getName() == null ? "" : b.getName();
                return an.compareTo(bn);
            }
        });
        if (hits.size() > limit) {
            return new ArrayList<KbSearchResult.BookHit>(hits.subList(0, limit));
        }
        return hits;
    }

    private int scoreBook(Book book, List<String> terms) {
        int score = 0;
        for (String term : terms) {
            if (contains(book.getName(), term)) {
                score += 3;
            }
            if (contains(book.getAuthor(), term)) {
                score += 2;
            }
            if (contains(book.getDescription(), term)) {
                score += 1;
            }
        }
        return score;
    }

    private boolean contains(String text, String term) {
        return text != null && term != null && !term.isEmpty()
            && text.toLowerCase().contains(term.toLowerCase());
    }

    private String snippet(String description) {
        if (description == null) {
            return "";
        }
        String trimmed = description.trim();
        if (trimmed.length() <= SNIPPET_LENGTH) {
            return trimmed;
        }
        return trimmed.substring(0, SNIPPET_LENGTH) + "\u2026";
    }

    private String normalizeQuery(String query) {
        if (query == null || query.trim().isEmpty()) {
            throw new IllegalArgumentException("\u67e5\u8be2\u5185\u5bb9\u4e0d\u80fd\u4e3a\u7a7a\uff0c\u8bf7\u8f93\u5165\u4e66\u540d\u3001\u4f5c\u8005\u6216\u95ee\u9898\u3002");
        }
        String normalized = query.trim().replaceAll("\\s+", " ");
        if (normalized.length() > MAX_QUERY_LENGTH) {
            throw new IllegalArgumentException(
                "\u67e5\u8be2\u5185\u5bb9\u592a\u957f\u4e86\uff0c\u8bf7\u63a7\u5236\u5728 " + MAX_QUERY_LENGTH + " \u4e2a\u5b57\u4ee5\u5185\u3002");
        }
        return normalized;
    }

    private int clampLimit(int limit) {
        if (limit <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.min(limit, MAX_LIMIT);
    }

    /**
     * Split on whitespace and common punctuation. A single unspaced
     * phrase stays one term (Chinese book titles / questions are
     * usually typed without spaces and matched as substrings).
     */
    static List<String> splitTerms(String query) {
        List<String> terms = new ArrayList<String>();
        for (String part : query.split("[\\s,\uff0c\u3002;\uff1b:\uff1a\u3001/\\\\|]+")) {
            String term = part.trim();
            if (!term.isEmpty() && !terms.contains(term)) {
                terms.add(term);
            }
        }
        if (terms.isEmpty()) {
            terms.add(query);
        }
        return terms;
    }
}
