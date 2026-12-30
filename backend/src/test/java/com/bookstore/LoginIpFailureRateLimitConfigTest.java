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
 * 登录失败 IP 限流配置键防错位回归（18:17 班注册限流键写错段的教训）：
 * LoginIpFailureRateLimitService 按 bookstore.auth.login-ip-failure-* 读
 * 配置，两份 yml 的键必须落在 auth 段且由 BOOKSTORE_LOGIN_IP_FAILURE_*
 * 环境变量驱动；API 测试直接注入属性测不出 yml 错位，故解析扁平键钉住。
 */
class LoginIpFailureRateLimitConfigTest {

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
    void productionYmlPutsLoginIpFailureLimitUnderAuthWithEnvPlaceholders() throws IOException {
        PropertySource<?> prod = load("application.yml");
        String limit = value(prod, "bookstore.auth.login-ip-failure-limit");
        String window = value(prod, "bookstore.auth.login-ip-failure-window-minutes");
        assertNotNull(limit, "生产 yml 必须在 bookstore.auth 下声明登录 IP 失败限流键");
        assertNotNull(window, "生产 yml 必须在 bookstore.auth 下声明登录 IP 失败窗口键");
        assertTrue(limit.contains("BOOKSTORE_LOGIN_IP_FAILURE_LIMIT:30"),
                "上限键须由环境变量驱动且默认 30");
        assertTrue(window.contains("BOOKSTORE_LOGIN_IP_FAILURE_WINDOW_MINUTES:10"),
                "窗口键须由环境变量驱动且默认 10");
    }

    @Test
    void h2YmlRelaxesLoginIpFailureLimitUnderAuthStillEnvDriven() throws IOException {
        PropertySource<?> h2 = load("application-h2.yml");
        String limit = value(h2, "bookstore.auth.login-ip-failure-limit");
        assertNotNull(limit, "H2 yml 必须在 bookstore.auth 下放宽登录 IP 失败限流键");
        assertTrue(limit.contains("BOOKSTORE_LOGIN_IP_FAILURE_LIMIT"),
                "H2 放宽值须仍可由同一环境变量收紧");
    }
}
