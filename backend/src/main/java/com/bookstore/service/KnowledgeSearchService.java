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
import java.util.stream.Stream;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
    private static final Logger log = LoggerFactory.getLogger(KnowledgeSearchService.class);
    /** 语义补充阈值：余弦低于此值不召回，避免无关书混入命中。 */
    static final double SEMANTIC_THRESHOLD = 0.35;
    private static final int SEMANTIC_CANDIDATE_LIMIT = 200;
    public static final int MAX_QUERY_LENGTH = 100;
    public static final int DEFAULT_LIMIT = 5;
    public static final int MAX_LIMIT = 20;
    private static final int SNIPPET_LENGTH = 80;
    private static final int PREVIEW_CANDIDATE_BOOK_LIMIT = 30;
    private static final String PREVIEW_SOURCE = "preview";
    /** 检索词总数上限：原始切词始终全量保留，仅对派生词截断，防止长句触发过多 LIKE 预筛。 */
    static final int MAX_TOTAL_TERMS = 12;
    /** 套话剥离最大轮次：每轮移除只会缩短字符串，配合轮次上限双重防死循环。 */
    private static final int MAX_STRIP_ROUNDS = 8;

    /** 疑问/寒暄套话表：按长度降序稳定排序（最长优先），不做泛化联想。 */
    private static final List<String> QUESTION_FILLER_PHRASES = Stream.of(
                    "请问一下", "麻烦问一下", "我想问一下", "我想问", "请问",
                    "帮我找一下", "帮我找", "帮我看看", "我想看", "我想找", "有没有",
                    "可以", "能不能", "能", "吗", "呢", "呀", "啊", "的书",
                    "多少钱", "怎么", "如何", "什么")
            .sorted(Comparator.comparingInt(String::length).reversed())
            .toList();

    /** 意图切分词表：剥离套话后若含这些词，把意图词与前后长度 >=2 的片段分别作为派生词。 */
    private static final List<String> INTENT_WORDS = List.of(
            "试读", "试看", "预览", "退货", "换货", "运费", "发货", "库存",
            "价格", "推荐", "订单", "注册", "登录", "密码");

    /**
     * 试读意图同义词：原句含「试看 / 预览 / 免费看」时补一个「试读」派生词。
     * 「邮费」不另补「运费」：FAQ-02 关键词已含「邮费」，且 KnowledgeBase 为双向子串匹配，原词即可命中。
     */
    private static final List<String> PREVIEW_SYNONYM_TRIGGERS = List.of("试看", "预览", "免费看");
    private static final String PREVIEW_SYNONYM_TARGET = "试读";
    /** 试读意图词：检索时只作意图信号降权计分，专有词（书名/章名/正文词）主导排序。 */
    private static final Set<String> PREVIEW_INTENT_TERMS = Set.of("试读", "试看", "预览", "免费看");

    private final BookRepository bookRepository;
    private final KnowledgeBase knowledgeBase;
    private final BookPreviewChapterRepository previewRepository;
    private final EmbeddingClient embeddingClient;
    /** 向量缓存：key=bookId/faq问题，内容哈希变化自动失效（后台改书/改 FAQ 后重算）。 */
    private final Map<String, CachedVector> vectorCache = new ConcurrentHashMap<>();

    private record CachedVector(int contentHash, double[] vector) {}

    /** 兼容只测书目与 FAQ 的纯单元测试构造器（不检索试读章节、无向量）。 */
    public KnowledgeSearchService(BookRepository bookRepository, KnowledgeBase knowledgeBase) {
        this(bookRepository, knowledgeBase, null, null);
    }

    public KnowledgeSearchService(BookRepository bookRepository,
                                  KnowledgeBase knowledgeBase,
                                  BookPreviewChapterRepository previewRepository) {
        this(bookRepository, knowledgeBase, previewRepository, null);
    }

    @Autowired
    public KnowledgeSearchService(BookRepository bookRepository,
                                  KnowledgeBase knowledgeBase,
                                  BookPreviewChapterRepository previewRepository,
                                  EmbeddingClient embeddingClient) {
        this.bookRepository = bookRepository;
        this.knowledgeBase = knowledgeBase;
        this.previewRepository = previewRepository;
        this.embeddingClient = embeddingClient;
    }

    public KbSearchResponse search(String query, int limit) {
        String normalized = normalizeQuery(query);
        int effectiveLimit = clampLimit(limit);
        List<String> terms = deriveTerms(normalized);
        List<BookHit> books = searchBooks(terms, effectiveLimit);
        List<FaqHit> faqs = knowledgeBase.searchFaqs(terms, effectiveLimit);
        // 向量语义补充（千问 Embedding）：无 Token/失败时原样返回关键词结果，不发外部请求。
        SemanticResult semantic = semanticSupplement(normalized, books, faqs, effectiveLimit);
        books = semantic.books();
        faqs = semantic.faqs();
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

    private record SemanticResult(List<BookHit> books, List<FaqHit> faqs) {}

    /**
     * 语义召回补充：query 与全店图书/FAQ 文本做向量余弦，阈值以上且关键词未命中的
     * 追加到命中尾部（关键词命中永远排前）。价格/库存仍取 book 表实时行，FAQ 原文引用，
     * 不产生任何新事实。任何失败都回退纯关键词结果。
     */
    private SemanticResult semanticSupplement(String query, List<BookHit> books, List<FaqHit> faqs, int limit) {
        if (embeddingClient == null || !embeddingClient.enabled()) {
            return new SemanticResult(books, faqs);
        }
        try {
            List<BookEntity> allBooks = bookRepository.findAll(PageRequest.of(0, SEMANTIC_CANDIDATE_LIMIT)).getContent();
            List<KnowledgeBase.FaqEntry> allFaqs = knowledgeBase.allFaqs();
            Map<String, String> textsByKey = new LinkedHashMap<>();
            for (BookEntity book : allBooks) {
                textsByKey.put("book:" + book.getId(),
                        nullToEmpty(book.getName()) + " " + nullToEmpty(book.getAuthor()) + " " + nullToEmpty(book.getDescription()));
            }
            for (KnowledgeBase.FaqEntry faq : allFaqs) {
                textsByKey.put("faq:" + faq.question(),
                        faq.question() + " " + String.join(" ", faq.keywords()) + " " + faq.answer());
            }
            Map<String, double[]> vectors = embedWithCache(query, textsByKey);
            double[] queryVector = vectors.get("__query__");
            if (queryVector == null) {
                return new SemanticResult(books, faqs);
            }
            Set<String> hitBookIds = books.stream().map(BookHit::id).collect(Collectors.toSet());
            List<BookHit> mergedBooks = new ArrayList<>(books);
            allBooks.stream()
                    .filter(book -> !hitBookIds.contains(book.getId()))
                    .map(book -> Map.entry(book, EmbeddingClient.cosine(queryVector, vectors.get("book:" + book.getId()))))
                    .filter(entry -> entry.getValue() >= SEMANTIC_THRESHOLD)
                    .sorted(Map.Entry.<BookEntity, Double>comparingByValue().reversed())
                    .limit(Math.max(0, limit - mergedBooks.size()))
                    .forEach(entry -> {
                        BookEntity book = entry.getKey();
                        mergedBooks.add(new BookHit(book.getId(), book.getName(), book.getAuthor(),
                                book.getPrice(), book.getStock(), snippet(book.getDescription()),
                                (int) Math.round(entry.getValue() * 10)));
                    });
            Set<String> hitQuestions = faqs.stream().map(FaqHit::question).collect(Collectors.toSet());
            List<FaqHit> mergedFaqs = new ArrayList<>(faqs);
            allFaqs.stream()
                    .filter(faq -> !hitQuestions.contains(faq.question()))
                    .map(faq -> Map.entry(faq, EmbeddingClient.cosine(queryVector, vectors.get("faq:" + faq.question()))))
                    .filter(entry -> entry.getValue() >= SEMANTIC_THRESHOLD)
                    .sorted(Map.Entry.<KnowledgeBase.FaqEntry, Double>comparingByValue().reversed())
                    .limit(Math.max(0, limit - mergedFaqs.size()))
                    .forEach(entry -> mergedFaqs.add(new FaqHit(entry.getKey().question(), entry.getKey().answer(),
                            (int) Math.round(entry.getValue() * 10))));
            return new SemanticResult(mergedBooks, mergedFaqs);
        } catch (Exception e) {
            log.warn("Semantic retrieval failed, keyword results only: {}", e.getMessage());
            return new SemanticResult(books, faqs);
        }
    }

    /** query 每次现算；图书/FAQ 向量按内容哈希缓存，只对新增/变更文本发请求。 */
    private Map<String, double[]> embedWithCache(String query, Map<String, String> textsByKey) {
        List<String> missingKeys = new ArrayList<>();
        List<String> missingTexts = new ArrayList<>();
        Map<String, double[]> vectors = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : textsByKey.entrySet()) {
            CachedVector cached = vectorCache.get(entry.getKey());
            if (cached != null && cached.contentHash() == entry.getValue().hashCode()) {
                vectors.put(entry.getKey(), cached.vector());
            } else {
                missingKeys.add(entry.getKey());
                missingTexts.add(entry.getValue());
            }
        }
        List<String> requestTexts = new ArrayList<>();
        requestTexts.add(query);
        requestTexts.addAll(missingTexts);
        List<double[]> embedded = embeddingClient.embed(requestTexts);
        if (embedded.size() != requestTexts.size()) {
            return Map.of();
        }
        vectors.put("__query__", embedded.get(0));
        for (int i = 0; i < missingKeys.size(); i++) {
            double[] vector = embedded.get(i + 1);
            vectors.put(missingKeys.get(i), vector);
            vectorCache.put(missingKeys.get(i),
                    new CachedVector(textsByKey.get(missingKeys.get(i)).hashCode(), vector));
        }
        return vectors;
    }

    private String nullToEmpty(String text) {
        return text == null ? "" : text;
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
                    if (PREVIEW_INTENT_TERMS.contains(term)) {
                        // 「试读/试看/预览」是意图词而非内容区分词：只给 1 分保底召回，
                        // 避免全店章节都因标题含「演示试读」刷屏、把指定书挤出前列。
                        if (contains(ch.title(), term) || contains(ch.content(), term)) score += 1;
                        continue;
                    }
                    if (contains(book.getName(), term)) score += 6;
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
        // 已有专有词命中（score>1）时，丢弃仅靠试读意图词保底召回的无关章节；
        // 纯意图查询（「可以试读吗」）全部为保底分，则原样保留作试读入口推荐。
        boolean hasSpecificHit = hits.stream().anyMatch(h -> h.score() > 1);
        return hits.stream()
                .filter(h -> !hasSpecificHit || h.score() > 1)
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
        for (String part : query.split("[\\s　,，。;；:：、/\\\\|？?！!]+")) {
            String term = part.trim();
            if (!term.isEmpty() && !terms.contains(term)) {
                terms.add(term);
            }
        }
        if (terms.isEmpty()) terms.add(query);
        return terms;
    }

    /**
     * 原始切词在前（全量保留、不删不改），后接去重后的派生词（长度一律 >=2，总数封顶 MAX_TOTAL_TERMS）。
     * 打分仍沿用原 scoreBook / searchFaqs / searchPreviews 口径：原始词与派生词同为一路召回，
     * 单字派生词（如「书」「看」）一律不加，避免泛词刷屏把无关书顶到前面。
     */
    static List<String> deriveTerms(String query) {
        List<String> rawTerms = splitTerms(query);
        List<String> derived = new ArrayList<>();
        Set<String> derivedSeen = new LinkedHashSet<>();

        for (String raw : rawTerms) {
            String core = stripFillers(raw);
            if (core.length() < 2) {
                continue;
            }
            addDerived(derived, derivedSeen, core);
            appendIntentPieces(core, derived, derivedSeen);
        }
        for (String trigger : PREVIEW_SYNONYM_TRIGGERS) {
            if (query.contains(trigger)) {
                addDerived(derived, derivedSeen, PREVIEW_SYNONYM_TARGET);
                break;
            }
        }

        List<String> terms = new ArrayList<>(rawTerms);
        for (String term : derived) {
            if (terms.size() >= MAX_TOTAL_TERMS) {
                break;
            }
            if (!terms.contains(term)) {
                terms.add(term);
            }
        }
        return terms;
    }

    private static String stripFillers(String term) {
        String current = term;
        for (int round = 0; round < MAX_STRIP_ROUNDS; round++) {
            String next = current;
            for (String phrase : QUESTION_FILLER_PHRASES) {
                if (next.contains(phrase)) {
                    next = next.replace(phrase, "");
                }
            }
            if (next.equals(current)) {
                break;
            }
            current = next;
            if (current.isEmpty()) {
                break;
            }
        }
        return current;
    }

    private static void appendIntentPieces(String core, List<String> derived, Set<String> derivedSeen) {
        int cursor = 0;
        while (cursor < core.length()) {
            int nextIndex = -1;
            String matched = null;
            for (String intent : INTENT_WORDS) {
                int idx = core.indexOf(intent, cursor);
                if (idx >= 0 && (nextIndex < 0 || idx < nextIndex)) {
                    nextIndex = idx;
                    matched = intent;
                }
            }
            if (matched == null) {
                addDerived(derived, derivedSeen, core.substring(cursor));
                return;
            }
            addDerived(derived, derivedSeen, core.substring(cursor, nextIndex));
            addDerived(derived, derivedSeen, matched);
            cursor = nextIndex + matched.length();
        }
    }

    private static void addDerived(List<String> derived, Set<String> derivedSeen, String candidate) {
        if (candidate != null && candidate.length() >= 2 && !candidate.isBlank()
                && derivedSeen.add(candidate)) {
            derived.add(candidate);
        }
    }

    private String escapeLike(String value) {
        return value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }
}
