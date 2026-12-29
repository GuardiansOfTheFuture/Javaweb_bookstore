package com.bookstore.security;

import com.bookstore.common.BusinessException;
import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 注册接口限流：POST /api/auth/register 公开无鉴权，不限流可被脚本批量刷号、
 * 撞库式试探用户名是否已被占用。
 *
 * 单 IP 滑动窗口：默认 10 次 / 10 分钟（BOOKSTORE_REGISTER_RATE_LIMIT_PER_WINDOW /
 * BOOKSTORE_REGISTER_RATE_LIMIT_WINDOW_MINUTES 可调，≤0 钳制为 1，与
 * AiChatRateLimitService / LoginThrottleService 同口径，没有「关闭」档）。
 * 阈值留了余量：正常用户输错重试、家人共用同一出口 IP 都不至于被误伤，
 * 脚本批量刷号则很快撞墙。
 *
 * 计数口径：进入业务层的全部尝试都计数（成功、重名、业务校验失败一视同仁），
 * 防「只数成功」时用重名请求无限试探用户名；参数格式错误在校验层先被 400
 * 拦下、不进业务层，不计数。被限流拒绝的请求本身不计数，避免刷接口的人把
 * 窗口一直顶满、正常用户永远等不到恢复。超限直接 429，不创建用户。
 *
 * 内存计数不落库：窗口 10 分钟、服务重启清零可接受；多实例部署时各实例
 * 独立计数，这是单端口单实例现状下的取舍，不假装分布式限流。过期条目在
 * 每次校验时顺手清理，IP 条目数异常膨胀时全量扫一遍过期项，防内存撑爆。
 * 客户端 IP 解析走共用的 ClientIpResolver（默认只认 remoteAddr，仅
 * BOOKSTORE_TRUST_PROXY_HEADERS=true 才读 X-Forwarded-For 第一跳）。
 */
@Service
public class RegisterRateLimitService {
    private static final int MAX_TRACKED_IPS = 10_000;

    private final int perWindow;
    private final long windowMillis;
    private final Clock clock;
    private final Map<String, Deque<Long>> hitsByIp = new HashMap<>();

    @Autowired
    public RegisterRateLimitService(
            @Value("${bookstore.auth.register-rate-limit-per-window:10}") int perWindow,
            @Value("${bookstore.auth.register-rate-limit-window-minutes:10}") int windowMinutes,
            Clock clock) {
        this.perWindow = Math.max(1, perWindow);
        this.windowMillis = Math.max(1, windowMinutes) * 60_000L;
        this.clock = clock;
    }

    /** 注册前校验并计数：超限抛 429 人话提示（不创建用户）；未超限记一次尝试。 */
    public synchronized void checkAllowed(String clientIp) {
        long now = clock.millis();
        long cutoff = now - windowMillis;
        String key = clientIp == null || clientIp.isBlank() ? "unknown" : clientIp;
        Deque<Long> hits = hitsByIp.get(key);
        if (hits != null) {
            prune(hits, cutoff);
            if (hits.isEmpty()) {
                hitsByIp.remove(key);
                hits = null;
            }
        }
        if (hits != null && hits.size() >= perWindow) {
            throw tooFrequent(hits.peekFirst(), now);
        }
        if (hits == null) {
            if (hitsByIp.size() >= MAX_TRACKED_IPS) {
                sweepExpired(cutoff);
            }
            hits = new ArrayDeque<>();
            hitsByIp.put(key, hits);
        }
        hits.addLast(now);
    }

    private BusinessException tooFrequent(Long oldestHit, long now) {
        long waitSeconds = oldestHit == null
                ? 1
                : Math.max(1, (oldestHit + windowMillis - now + 999) / 1000);
        String wait = waitSeconds >= 60
                ? "约 " + ((waitSeconds + 59) / 60) + " 分钟"
                : "约 " + waitSeconds + " 秒";
        return BusinessException.tooManyRequests("注册太频繁了，请" + wait + "后再试");
    }

    private void prune(Deque<Long> hits, long cutoff) {
        while (!hits.isEmpty() && hits.peekFirst() <= cutoff) {
            hits.pollFirst();
        }
    }

    private void sweepExpired(long cutoff) {
        hitsByIp.values().forEach(hits -> prune(hits, cutoff));
        hitsByIp.entrySet().removeIf(entry -> entry.getValue().isEmpty());
    }
}
