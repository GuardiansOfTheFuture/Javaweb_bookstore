package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

/**
 * 注册限流配置键防错位回归：RegisterRateLimitService 按
 * bookstore.auth.register-rate-limit-* 读配置，生产 application.yml 曾把两键
 * 误写在 bookstore.notification.* 下，导致 README 承诺的环境变量
 * BOOKSTORE_REGISTER_RATE_LIMIT_* 在生产 profile 下永远不生效（永远走代码
 * 默认值 10/10）。既有 API 测试直接注入 bookstore.auth.* 属性测不出错位，
 * 故本测试直接解析类路径两份 yml 的扁平键，钉住键的归属段与环境变量占位符。
 */
class RegisterRateLimitConfigTest {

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
    void productionYmlPutsRegisterRateLimitUnderAuthWithEnvPlaceholders() throws IOException {
        PropertySource<?> prod = load("application.yml");
        String perWindow = value(prod, "bookstore.auth.register-rate-limit-per-window");
        String windowMinutes = value(prod, "bookstore.auth.register-rate-limit-window-minutes");
        assertNotNull(perWindow, "生产 yml 必须在 bookstore.auth 下声明注册限流次数键");
        assertNotNull(windowMinutes, "生产 yml 必须在 bookstore.auth 下声明注册限流窗口键");
        assertTrue(perWindow.contains("BOOKSTORE_REGISTER_RATE_LIMIT_PER_WINDOW"),
                "次数键须由 BOOKSTORE_REGISTER_RATE_LIMIT_PER_WINDOW 环境变量驱动");
        assertTrue(windowMinutes.contains("BOOKSTORE_REGISTER_RATE_LIMIT_WINDOW_MINUTES"),
                "窗口键须由 BOOKSTORE_REGISTER_RATE_LIMIT_WINDOW_MINUTES 环境变量驱动");
    }

    @Test
    void h2YmlKeepsRelaxedRegisterRateLimitUnderAuth() throws IOException {
        PropertySource<?> h2 = load("application-h2.yml");
        String perWindow = value(h2, "bookstore.auth.register-rate-limit-per-window");
        assertNotNull(perWindow, "H2 yml 必须在 bookstore.auth 下放宽注册限流次数键");
        assertTrue(perWindow.contains("BOOKSTORE_REGISTER_RATE_LIMIT_PER_WINDOW"),
                "H2 放宽值须仍可由同一环境变量收紧");
    }

    @Test
    void noRegisterRateLimitKeysUnderNotificationInEitherYml() throws IOException {
        for (String resource : List.of("application.yml", "application-h2.yml")) {
            PropertySource<?> source = load(resource);
            assertNull(value(source, "bookstore.notification.register-rate-limit-per-window"),
                    resource + " 的 notification 段不得再留注册限流死键");
            assertNull(value(source, "bookstore.notification.register-rate-limit-window-minutes"),
                    resource + " 的 notification 段不得再留注册限流死键");
        }
    }
}
