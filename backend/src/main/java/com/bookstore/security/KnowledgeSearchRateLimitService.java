package com.bookstore.security;

import com.bookstore.common.BusinessException;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 知识库搜索接口限流：GET /api/kb/search 公开无鉴权，且每次检索走
 * semanticSupplement——Embedding 启用时每次请求都把 query 发去外部
 * Embedding 接口，不限流等于绕过 /api/ai/chat 的双层限流、把付费额度
 * 敞开给任何人刷；无 Token 时也是未鉴权的 DB 负载（LIKE 预筛+试读扫描）。
 *
 * 双层滑动窗口（60 秒）：单 IP 上限挡单点刷接口，全局上限挡多 IP 分布式
 * 刷爆额度。默认 60/300（比 ai/chat 宽松：无 LLM 生成，且后台检索测试
 * 复用此接口）。阈值由 BOOKSTORE_KB_RATE_LIMIT_PER_MINUTE /
 * BOOKSTORE_KB_RATE_LIMIT_GLOBAL_PER_MINUTE 配置，≤0 钳制为 1（与
 * AiChatRateLimitService 同口径；想放宽就调大，没有「关闭」档）。
 * 独立计数桶，不与 ai/chat 互吃额度；只在 KnowledgeController 层校验，
 * AI 对话内部调用 KnowledgeSearchService 不被双重计数。
 *
 * 内存计数不落库：窗口仅 60 秒，服务重启清零可接受；多实例部署时各实例
 * 独立计数（全局上限实际为单实例上限），这是单端口单实例现状下的取舍，
 * 不假装分布式限流。过期条目在每次校验时顺手清理，IP 条目数异常膨胀时
 * 全量扫一遍过期项，防内存被伪造 IP 撑爆。
 *
 * 客户端 IP 默认只认 remoteAddr；仅当 BOOKSTORE_TRUST_PROXY_HEADERS=true
 * （部署在可信反向代理之后）才读 X-Forwarded-For 第一跳，否则伪造该头
 * 即可绕过单 IP 限流。
 */
@Service
public class KnowledgeSearchRateLimitService {
    static final long WINDOW_MILLIS = 60_000L;
    private static final int MAX_TRACKED_IPS = 10_000;

    private final int perIpPerMinute;
    private final int globalPerMinute;
    private final ClientIpResolver clientIpResolver;
    private final Clock clock;

    private final Map<String, Deque<Long>> hitsByIp = new HashMap<>();
    private final Deque<Long> globalHits = new ArrayDeque<>();

    @Autowired
    public KnowledgeSearchRateLimitService(
            @Value("${bookstore.kb.rate-limit-per-minute:60}") int perIpPerMinute,
            @Value("${bookstore.kb.rate-limit-global-per-minute:300}") int globalPerMinute,
            ClientIpResolver clientIpResolver,
            Clock clock) {
        this.perIpPerMinute = Math.max(1, perIpPerMinute);
        this.globalPerMinute = Math.max(1, globalPerMinute);
        this.clientIpResolver = clientIpResolver;
        this.clock = clock;
    }

    /** 单元测试便捷构造：IP 解析口径与共用组件一致。 */
    public KnowledgeSearchRateLimitService(int perIpPerMinute, int globalPerMinute,
                           boolean trustProxyHeaders, Clock clock) {
        this(perIpPerMinute, globalPerMinute, new ClientIpResolver(trustProxyHeaders), clock);
    }

    /** 解析客户端 IP：委托共用的 ClientIpResolver（与注册限流同一口径）。 */
    public String resolveClientIp(HttpServletRequest request) {
        return clientIpResolver.resolve(request);
    }

    /**
     * 进入检索前校验并计数：任一层超限抛 429 人话提示（不查知识库、
     * 不触发 Embedding 外呼）；未超限则记一次。被拒的请求不计数，避免刷接口的人
     * 把窗口一直顶满、正常用户永远等不到恢复。
     */
    public synchronized void checkAllowed(String clientIp) {
        long now = clock.millis();
        long cutoff = now - WINDOW_MILLIS;
        prune(globalHits, cutoff);

        String key = clientIp == null || clientIp.isBlank() ? "unknown" : clientIp;
        Deque<Long> ipHits = hitsByIp.get(key);
        if (ipHits != null) {
            prune(ipHits, cutoff);
            if (ipHits.isEmpty()) {
                hitsByIp.remove(key);
                ipHits = null;
            }
        }

        if (ipHits != null && ipHits.size() >= perIpPerMinute) {
            throw tooFrequent(ipHits.peekFirst(), now);
        }
        if (globalHits.size() >= globalPerMinute) {
            throw tooFrequent(globalHits.peekFirst(), now);
        }

        if (ipHits == null) {
            if (hitsByIp.size() >= MAX_TRACKED_IPS) {
                sweepExpired(cutoff);
            }
            ipHits = new ArrayDeque<>();
            hitsByIp.put(key, ipHits);
        }
        ipHits.addLast(now);
        globalHits.addLast(now);
    }

    private BusinessException tooFrequent(Long oldestHit, long now) {
        long waitSeconds = oldestHit == null
                ? 1
                : Math.max(1, (oldestHit + WINDOW_MILLIS - now + 999) / 1000);
        return BusinessException.tooManyRequests(
                "搜索太频繁了，请约 " + waitSeconds + " 秒后再试");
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
