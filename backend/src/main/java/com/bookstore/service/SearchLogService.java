package com.bookstore.service;

import com.bookstore.domain.SearchLogEntity;
import com.bookstore.dto.HotKeywordDto;
import com.bookstore.dto.ZeroResultKeywordDto;
import com.bookstore.repository.SearchLogRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 搜索日志与热门搜索词：
 * 1) 只存规范化关键词 / 总结果数 / created_at，绝不存任何个人信息；
 * 2) 写入走 REQUIRES_NEW 独立事务（独立 TransactionTemplate，在搜索只读事务结束后才调用），
 *    任何异常只打 warn 日志，绝不影响搜索接口结果；
 * 3) 聚合只取近 7 天真实数据，无数据返回空列表，绝不塞默认词/演示词；
 * 4) 保留期 90 天（与零结果报表最长窗口同源）：记录搜索时在同一独立事务内
 *    机会式清理更早的行，参照登录时顺带清理过期会话的模式，不上定时任务；
 *    90 天以前的行任何查询都用不到，留着只会让表无限增长。
 */
@Service
public class SearchLogService {
    private static final Logger log = LoggerFactory.getLogger(SearchLogService.class);

    public static final int MAX_KEYWORD_LENGTH = 50;
    public static final int DEFAULT_HOT_LIMIT = 8;
    public static final int MAX_HOT_LIMIT = 20;
    public static final int DEFAULT_ZERO_RESULT_DAYS = 30;
    public static final int MIN_ZERO_RESULT_DAYS = 1;
    public static final int MAX_ZERO_RESULT_DAYS = 90;
    public static final int DEFAULT_ZERO_RESULT_LIMIT = 20;
    public static final int MAX_ZERO_RESULT_LIMIT = 50;
    /** 保留期（天）：与零结果报表最长窗口同源，改窗口自动跟随，窗口内行绝不误删。 */
    public static final int RETENTION_DAYS = MAX_ZERO_RESULT_DAYS;
    private static final long DEDUP_WINDOW_SECONDS = 60;
    private static final long HOT_WINDOW_DAYS = 7;

    private final SearchLogRepository repository;
    private final TransactionTemplate logTransactionTemplate;
    private final Clock clock;

    @Autowired
    public SearchLogService(SearchLogRepository repository,
                            PlatformTransactionManager transactionManager,
                            Clock clock) {
        this.repository = repository;
        this.clock = clock;
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.logTransactionTemplate = template;
    }

    /** 规范化：去首尾空白、连续空白合并为单个空格、英文字母转小写（Locale.ROOT）、超长截断到 50 字。 */
    public static String normalizeKeyword(String raw) {
        if (raw == null) return "";
        String normalized = raw.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
        return normalized.length() > MAX_KEYWORD_LENGTH
                ? normalized.substring(0, MAX_KEYWORD_LENGTH)
                : normalized;
    }

    /**
     * 记录一次搜索（调用方负责仅在 GET /api/books 带非空 q 且 page=1 时调用）。
     * 60 秒去重：落库前在同一独立事务内查该规范化词是否已有 created_at > now-60s 的行。
     */
    public void recordSearch(String rawKeyword, long totalCount) {
        try {
            String keyword = normalizeKeyword(rawKeyword);
            if (keyword.isEmpty()) return;
            int resultCount = totalCount < 0 ? 0
                    : totalCount > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) totalCount;
            LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
            LocalDateTime dedupAfter = now.minusSeconds(DEDUP_WINDOW_SECONDS);
            logTransactionTemplate.executeWithoutResult(status -> {
                // 保留期机会式清理（在去重 return 之前，去重命中也照常清理）：
                // 与写入同事务，清理失败会连带本次日志不落库——日志本就是
                // best-effort 且外层 try/catch 隔离，可接受；只记行数不记关键词。
                int purged = repository.deleteByCreatedAtBefore(now.minusDays(RETENTION_DAYS));
                if (purged > 0) {
                    log.info("搜索日志保留期清理：删除 {} 行超过 {} 天的旧日志", purged, RETENTION_DAYS);
                }
                if (repository.existsByKeywordAndCreatedAtAfter(keyword, dedupAfter)) {
                    return;
                }
                SearchLogEntity entity = new SearchLogEntity();
                entity.setId(UUID.randomUUID().toString());
                entity.setKeyword(keyword);
                entity.setResultCount(resultCount);
                entity.setCreatedAt(now);
                repository.save(entity);
            });
        } catch (Exception e) {
            log.warn("搜索日志记录失败（已忽略，不影响搜索结果）：error={}", e.toString());
        }
    }

    /**
     * 近 7 天热门词（公开）：created_at >= now-7天。
     * limit 口径（选定「钳制 + 默认回退」，不抛 400）：
     * 不传/空白/非整数解析失败 → 默认 8；可解析整数越界 → 钳制到 1~20（如 0/-5→1，50→20）。
     */
    public List<HotKeywordDto> hotKeywords(String limitParam) {
        int limit = parseHotLimit(limitParam);
        LocalDateTime since = LocalDateTime.now(clock).minusDays(HOT_WINDOW_DAYS);
        return repository.findHotKeywords(since, PageRequest.of(0, limit)).stream()
                .map(row -> new HotKeywordDto((String) row[0], ((Number) row[1]).longValue()))
                .toList();
    }

    private int parseHotLimit(String limitParam) {
        if (limitParam == null || limitParam.isBlank()) return DEFAULT_HOT_LIMIT;
        try {
            int parsed = Integer.parseInt(limitParam.trim());
            return Math.min(MAX_HOT_LIMIT, Math.max(1, parsed));
        } catch (NumberFormatException e) {
            return DEFAULT_HOT_LIMIT;
        }
    }

    /**
     * 后台零结果搜索词（近 days 天）：只聚合 result_count=0 的行，created_at >= LocalDateTime.now(clock)-days 天。
     * days 与 limit 采用与热门词一致的「钳制 + 默认回退（不 400）」口径：
     * - days：不传/空白/非整数 → 默认 30；整数越界钳制到 1~90（如 0/-3→1，120→90）。
     * - limit：不传/空白/非整数 → 默认 20；整数越界钳制到 1~50（如 0/-5→1，99→50）。
     * 排序 count 降序 → lastSearchedAt 降序 → keyword 升序由数据库完成；无数据返回空列表 []，绝不塞演示词。
     */
    public List<ZeroResultKeywordDto> zeroResultKeywords(String daysParam, String limitParam) {
        int days = clampInt(daysParam, DEFAULT_ZERO_RESULT_DAYS, MIN_ZERO_RESULT_DAYS, MAX_ZERO_RESULT_DAYS);
        int limit = clampInt(limitParam, DEFAULT_ZERO_RESULT_LIMIT, 1, MAX_ZERO_RESULT_LIMIT);
        LocalDateTime since = LocalDateTime.now(clock).minusDays(days);
        return repository.findZeroResultKeywords(since, PageRequest.of(0, limit)).stream()
                .map(row -> new ZeroResultKeywordDto(
                        (String) row[0], ((Number) row[1]).longValue(), (LocalDateTime) row[2]))
                .toList();
    }

    private int clampInt(String param, int defaultValue, int min, int max) {
        if (param == null || param.isBlank()) return defaultValue;
        try {
            int parsed = Integer.parseInt(param.trim());
            return Math.min(max, Math.max(min, parsed));
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }
}
