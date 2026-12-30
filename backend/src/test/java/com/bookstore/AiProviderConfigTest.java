package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

/**
 * 生产 AI 配置防漂移：默认接阿里云百炼 DeepSeek v4.1 Flash，
 * Key 由 ALI-KEY 环境变量驱动，思考档位默认最低 minimal。
 */
class AiProviderConfigTest {

    private final YamlPropertySourceLoader loader = new YamlPropertySourceLoader();

    private PropertySource<?> production() throws IOException {
        List<PropertySource<?>> sources = loader.load("application.yml", new ClassPathResource("application.yml"));
        assertTrue(!sources.isEmpty(), "application.yml 应能解析出配置");
        return sources.get(0);
    }

    private static String value(PropertySource<?> source, String key) {
        Object raw = source.getProperty(key);
        return raw == null ? null : String.valueOf(raw);
    }

    @Test
    void productionDefaultsToAliyunDeepSeekFlashWithMinimalReasoning() throws IOException {
        PropertySource<?> prod = production();
        String apiKey = value(prod, "bookstore.ai.api-key");
        assertTrue(apiKey.contains("ALI-KEY"), "API Key 须优先读取系统用户环境变量 ALI-KEY");
        assertEquals("${BOOKSTORE_AI_BASE_URL:https://ws-02w9ry89tsm6g0t7.cn-beijing.maas.aliyuncs.com/compatible-mode/v1}",
                value(prod, "bookstore.ai.base-url"));
        assertEquals("${BOOKSTORE_AI_MODEL:deepseek-v4.1-flash}",
                value(prod, "bookstore.ai.model"));
        assertEquals("${BOOKSTORE_AI_FALLBACK_MODEL:deepseek-v4.1-flash-1214}",
                value(prod, "bookstore.ai.fallback-model"));
        assertEquals("${BOOKSTORE_AI_REASONING_EFFORT:minimal}",
                value(prod, "bookstore.ai.reasoning-effort"));
        assertEquals("${BOOKSTORE_AI_EMBEDDING_MODEL:qwen3.7-text-embedding-flash}",
                value(prod, "bookstore.ai.embedding-model"));
        assertEquals("${BOOKSTORE_AI_EMBEDDING_ENABLED:true}",
                value(prod, "bookstore.ai.embedding-enabled"));
    }
}
