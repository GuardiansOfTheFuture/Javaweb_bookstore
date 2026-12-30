package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.bookstore.domain.CartItemEntity;
import com.bookstore.domain.OrderEntity;
import com.bookstore.domain.SearchLogEntity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * 核心热路径索引防漏配回归：生产 ddl-auto=none，索引要同时落在三处才算数——
 * 实体 @Index（H2 create-drop 建表）、sql/bookstore.sql（新装库基准）、
 * sql/migration-2026-12-30-hot-path-indexes.sql（已有旧库幂等迁移）。
 * 任一处漏写，生产 MySQL 就继续全表扫且没人会发现，故本测试三处一起钉住：
 * ①实体注解里索引名与列顺序正确；②两份 SQL 文本都含四个索引名。
 */
class HotPathIndexTest {

    private static final Map<String, String> EXPECTED = Map.of(
            "orders_user_ordertime_idx", "user_id, ordertime",
            "orders_status_ordertime_idx", "status, ordertime",
            "cart_item_updated_at_idx", "updated_at",
            "search_log_created_at_idx", "created_at");

    private static Map<String, String> entityIndexes(Class<?> entity) {
        Table table = entity.getAnnotation(Table.class);
        return Arrays.stream(table.indexes())
                .collect(Collectors.toMap(Index::name, Index::columnList));
    }

    @Test
    void entitiesDeclareHotPathIndexesWithColumnOrder() {
        Map<String, String> orders = entityIndexes(OrderEntity.class);
        assertEquals(EXPECTED.get("orders_user_ordertime_idx"),
                orders.get("orders_user_ordertime_idx"), "orders 我的订单分页索引");
        assertEquals(EXPECTED.get("orders_status_ordertime_idx"),
                orders.get("orders_status_ordertime_idx"), "orders 后台状态列表索引");
        assertEquals(EXPECTED.get("cart_item_updated_at_idx"),
                entityIndexes(CartItemEntity.class).get("cart_item_updated_at_idx"),
                "cart_item 废弃清理索引");
        assertEquals(EXPECTED.get("search_log_created_at_idx"),
                entityIndexes(SearchLogEntity.class).get("search_log_created_at_idx"),
                "search_log 保留期清理索引");
    }

    /** 从 backend 模块目录向上找仓库根（sql/ 所在层），找不到明确失败不静默跳过。 */
    private static Path repoSql(String fileName) {
        Path dir = Path.of("").toAbsolutePath();
        for (int i = 0; i < 4 && dir != null; i++) {
            Path candidate = dir.resolve("sql").resolve(fileName);
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
            dir = dir.getParent();
        }
        return fail("找不到 sql/" + fileName + "（当前目录 " + Path.of("").toAbsolutePath() + "）");
    }

    @Test
    void sqlBaselineAndMigrationBothContainHotPathIndexes() throws IOException {
        String baseline = Files.readString(repoSql("bookstore.sql"));
        String migration = Files.readString(repoSql("migration-2026-12-30-hot-path-indexes.sql"));
        for (String indexName : EXPECTED.keySet()) {
            assertTrue(baseline.contains(indexName),
                    "sql/bookstore.sql 应含索引 " + indexName);
            assertTrue(migration.contains(indexName),
                    "迁移脚本应含索引 " + indexName);
        }
    }
}
