package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bookstore.domain.SearchLogEntity;
import com.bookstore.repository.SearchLogRepository;
import com.bookstore.service.SearchLogService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/**
 * search_log 90 天保留期机会式清理测试（真实 H2）：记录搜索时同事务删除
 * 严格早于 now-90 天的行，窗口内行绝不误删，去重命中也照常清理。
 * 不测恰好 90 天边界（种子时间与服务 now 之间存在时钟竞态，口径为严格小于）。
 * 自建 UUID 前缀关键词隔离数据，用例后按前缀清理，不影响其他测试类。
 */
@SpringBootTest
@ActiveProfiles("h2")
class SearchLogRetentionApiTest {

    @Autowired SearchLogRepository searchLogRepository;
    @Autowired SearchLogService searchLogService;
    @Autowired Clock clock;

    private final String prefix = "retention-" + UUID.randomUUID().toString().substring(0, 8) + "-";

    @AfterEach
    void cleanup() {
        searchLogRepository.findAll().stream()
                .filter(row -> row.getKeyword().startsWith(prefix))
                .forEach(searchLogRepository::delete);
    }

    private SearchLogEntity seed(String suffix, long daysAgo) {
        SearchLogEntity row = new SearchLogEntity();
        row.setId(UUID.randomUUID().toString());
        row.setKeyword(prefix + suffix);
        row.setResultCount(0);
        row.setCreatedAt(LocalDateTime.now(clock).minusDays(daysAgo));
        return searchLogRepository.save(row);
    }

    private long countBySuffix(String suffix) {
        return searchLogRepository.findAll().stream()
                .filter(row -> row.getKeyword().equals(prefix + suffix))
                .count();
    }

    @Test
    void recordSearchPurgesRowsOlderThanRetentionAndKeepsWindowRows() {
        seed("old91", 91);
        seed("old100", 100);
        seed("keep89", 89);
        seed("keep1", 1);

        searchLogService.recordSearch(prefix + "fresh", 3);

        assertEquals(0, countBySuffix("old91"), "91 天前的行应被保留期清理删除");
        assertEquals(0, countBySuffix("old100"), "100 天前的行应被保留期清理删除");
        assertEquals(1, countBySuffix("keep89"), "89 天前的行在 90 天窗口内，绝不误删");
        assertEquals(1, countBySuffix("keep1"), "1 天前的行应保留");
        assertEquals(1, countBySuffix("fresh"), "本次搜索日志应正常落库");
    }

    @Test
    void dedupHitStillPurgesExpiredRowsWithoutDuplicatingKeyword() {
        searchLogService.recordSearch(prefix + "dup", 5);
        assertEquals(1, countBySuffix("dup"));
        seed("stale95", 95);

        // 60 秒内同词再记：去重命中不重复落库，但清理在去重 return 之前执行
        searchLogService.recordSearch(prefix + "dup", 5);

        assertEquals(1, countBySuffix("dup"), "去重命中不应重复落库");
        assertEquals(0, countBySuffix("stale95"), "去重命中时过期行仍应被清理");
        assertTrue(SearchLogService.RETENTION_DAYS == SearchLogService.MAX_ZERO_RESULT_DAYS,
                "保留期应与零结果报表最长窗口同源");
    }
}
