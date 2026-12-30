package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

/**
 * 知识库搜索限流配置键防错位回归（18:17 班注册限流键写错段的教训）：
 * KnowledgeSearchRateLimitService 按 bookstore.kb.rate-limit-* 读配置，
 * 两份 yml 的键必须落在 kb 段且由 BOOKSTORE_KB_RATE_LIMIT_* 环境变量
 * 驱动；API 测试直接注入属性测不出 yml 错位，故直接解析扁平键钉住。
 */
class KnowledgeSearchRateLimitConfigTest {

    private final YamlPropertySourceLoader loader = new YamlPropertySourceLoader();

    private PropertySource<?> load(String resource) throws IOException {
        List<PropertySource<?>> sources = loader.load(resource, new ClassPathResource(resource));
        assertTrue(!sources.isEmpty(), resource + " 应能解析出配置");
        return sources.get(0);
    }

    private static String value(PropertySource<?> source, String key) {
        Object raw = source.getProperty(key);
        return raw == null ? null : String.valueOf(raw);
    }

    @Test
    void productionYmlPutsKbRateLimitUnderKbWithEnvPlaceholders() throws IOException {
        PropertySource<?> prod = load("application.yml");
        String perMinute = value(prod, "bookstore.kb.rate-limit-per-minute");
        String global = value(prod, "bookstore.kb.rate-limit-global-per-minute");
        assertNotNull(perMinute, "生产 yml 必须在 bookstore.kb 下声明单 IP 限流键");
        assertNotNull(global, "生产 yml 必须在 bookstore.kb 下声明全局限流键");
        assertTrue(perMinute.contains("BOOKSTORE_KB_RATE_LIMIT_PER_MINUTE:60"),
                "单 IP 键须由环境变量驱动且默认 60");
        assertTrue(global.contains("BOOKSTORE_KB_RATE_LIMIT_GLOBAL_PER_MINUTE:300"),
                "全局键须由环境变量驱动且默认 300");
    }

    @Test
    void h2YmlRelaxesKbRateLimitUnderKbStillEnvDriven() throws IOException {
        PropertySource<?> h2 = load("application-h2.yml");
        String perMinute = value(h2, "bookstore.kb.rate-limit-per-minute");
        String global = value(h2, "bookstore.kb.rate-limit-global-per-minute");
        assertNotNull(perMinute, "H2 yml 必须在 bookstore.kb 下放宽单 IP 限流键");
        assertNotNull(global, "H2 yml 必须在 bookstore.kb 下放宽全局限流键");
        assertTrue(perMinute.contains("BOOKSTORE_KB_RATE_LIMIT_PER_MINUTE"),
                "H2 放宽值须仍可由同一环境变量收紧");
        assertTrue(global.contains("BOOKSTORE_KB_RATE_LIMIT_GLOBAL_PER_MINUTE"),
                "H2 放宽值须仍可由同一环境变量收紧");
    }
}
