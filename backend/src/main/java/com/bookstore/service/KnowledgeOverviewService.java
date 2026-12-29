package com.bookstore.service;

import com.bookstore.dto.KnowledgeOverviewDto;
import com.bookstore.dto.ZeroResultKeywordDto;
import com.bookstore.repository.BookPreviewChapterRepository;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CategoryRepository;
import com.bookstore.repository.FaqRepository;
import com.bookstore.repository.SearchLogRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 知识库概览聚合：全部走单条 count / distinct count / 既有 Top 聚合查询，无逐书或逐条 N+1。 */
@Service
public class KnowledgeOverviewService {
    public static final int ZERO_RESULT_WINDOW_DAYS = 30;
    private static final int ZERO_RESULT_TOP_LIMIT = 10;

    private final BookRepository bookRepository;
    private final CategoryRepository categoryRepository;
    private final FaqRepository faqRepository;
    private final BookPreviewChapterRepository previewRepository;
    private final SearchLogRepository searchLogRepository;
    private final SearchLogService searchLogService;
    private final Clock clock;

    public KnowledgeOverviewService(BookRepository bookRepository,
                                    CategoryRepository categoryRepository,
                                    FaqRepository faqRepository,
                                    BookPreviewChapterRepository previewRepository,
                                    SearchLogRepository searchLogRepository,
                                    SearchLogService searchLogService,
                                    Clock clock) {
        this.bookRepository = bookRepository;
        this.categoryRepository = categoryRepository;
        this.faqRepository = faqRepository;
        this.previewRepository = previewRepository;
        this.searchLogRepository = searchLogRepository;
        this.searchLogService = searchLogService;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public KnowledgeOverviewDto getOverview() {
        LocalDateTime since = LocalDateTime.now(clock).minusDays(ZERO_RESULT_WINDOW_DAYS);
        long zeroDistinct = searchLogRepository.countDistinctZeroResultKeywords(since);
        java.util.List<ZeroResultKeywordDto> zeroTop = searchLogService.zeroResultKeywords(
                String.valueOf(ZERO_RESULT_WINDOW_DAYS), String.valueOf(ZERO_RESULT_TOP_LIMIT));
        return new KnowledgeOverviewDto(
                bookRepository.count(),
                categoryRepository.count(),
                faqRepository.count(),
                faqRepository.countByEnabledTrue(),
                previewRepository.count(),
                previewRepository.countDistinctBookIds(),
                ZERO_RESULT_WINDOW_DAYS,
                zeroDistinct,
                zeroTop);
    }
}
