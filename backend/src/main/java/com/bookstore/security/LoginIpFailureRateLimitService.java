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
 * 登录失败的 IP 维度限流：与 LoginThrottleService（按用户名锁定）互补。
 *
 * 按用户名锁定挡不住同一 IP 换着用户名做密码喷洒/撞库——每个用户名只试
 * 一两次永远碰不到锁定阈值，每次失败还白烧一次 PBKDF2 校验算力。本服务
 * 按 IP 统计失败次数：默认单 IP 30 次失败 / 10 分钟
 * （BOOKSTORE_LOGIN_IP_FAILURE_LIMIT / BOOKSTORE_LOGIN_IP_FAILURE_WINDOW_MINUTES
 * 可调，≤0 钳制为 1，与 RegisterRateLimitService 同口径，没有「关闭」档）。
 * 阈值比单账号锁定宽松得多：只统计失败，正常用户输对口令不计数、成功
 * 登录也不清零（防拿一个有效账号反复重置计数继续喷洒）；家人/宿舍共用
 * 同一出口 IP，10 分钟内凑满 30 次失败才会撞墙。
 *
 * 口径：校验前 checkAllowed 只读判定、超限抛 429（被拒请求不计数，避免
 * 攻击者把窗口一直顶满）；401 失败后 recordFailure 记一次。用户名锁定
 * 拒绝（锁定期内连正确口令也拒）不记 IP 失败——那不是一次口令校验，
 * 且避免借锁定状态把共享 IP 的计数顶满误伤他人。
 *
 * 内存计数不落库：窗口 10 分钟、服务重启清零可接受；多实例部署时各实例
 * 独立计数，这是单端口单实例现状下的取舍，不假装分布式限流。过期条目在
 * 每次访问时顺手清理，IP 条目数异常膨胀时全量扫一遍过期项，防内存撑爆。
 * 客户端 IP 解析走共用的 ClientIpResolver。
 */
@Service
public class LoginIpFailureRateLimitService {
    private static final int MAX_TRACKED_IPS = 10_000;

    private final int failureLimit;
    private final long windowMillis;
    private final Clock clock;
    private final Map<String, Deque<Long>> failuresByIp = new HashMap<>();

    @Autowired
    public LoginIpFailureRateLimitService(
            @Value("${bookstore.auth.login-ip-failure-limit:30}") int failureLimit,
            @Value("${bookstore.auth.login-ip-failure-window-minutes:10}") int windowMinutes,
            Clock clock) {
        this.failureLimit = Math.max(1, failureLimit);
        this.windowMillis = Math.max(1, windowMinutes) * 60_000L;
        this.clock = clock;
    }

    /** 登录校验前调用：窗口内失败已达上限抛 429 人话提示；未超限不计数。 */
    public synchronized void checkAllowed(String clientIp) {
        long now = clock.millis();
        Deque<Long> failures = pruneAndGet(key(clientIp), now - windowMillis);
        if (failures != null && failures.size() >= failureLimit) {
            throw tooFrequent(failures.peekFirst(), now);
        }
    }

    /** 登录 401 失败后记一次；成功登录不调用本方法（不计数也不清零）。 */
    public synchronized void recordFailure(String clientIp) {
        long now = clock.millis();
        String key = key(clientIp);
        Deque<Long> failures = pruneAndGet(key, now - windowMillis);
        if (failures == null) {
            if (failuresByIp.size() >= MAX_TRACKED_IPS) {
                sweepExpired(now - windowMillis);
            }
            failures = new ArrayDeque<>();
            failuresByIp.put(key, failures);
        }
        failures.addLast(now);
    }

    private String key(String clientIp) {
        return clientIp == null || clientIp.isBlank() ? "unknown" : clientIp;
    }

    /** 取该 IP 的失败队列并清掉窗口外的时间戳；清完为空则移除条目返回 null。 */
    private Deque<Long> pruneAndGet(String key, long cutoff) {
        Deque<Long> failures = failuresByIp.get(key);
        if (failures == null) {
            return null;
        }
        prune(failures, cutoff);
        if (failures.isEmpty()) {
            failuresByIp.remove(key);
            return null;
        }
        return failures;
    }

    private BusinessException tooFrequent(Long oldestFailure, long now) {
        long waitSeconds = oldestFailure == null
                ? 1
                : Math.max(1, (oldestFailure + windowMillis - now + 999) / 1000);
        String wait = waitSeconds >= 60
                ? "约 " + ((waitSeconds + 59) / 60) + " 分钟"
                : "约 " + waitSeconds + " 秒";
        return BusinessException.tooManyRequests("登录失败次数过多，请" + wait + "后再试");
    }

    private void prune(Deque<Long> failures, long cutoff) {
        while (!failures.isEmpty() && failures.peekFirst() <= cutoff) {
            failures.pollFirst();
        }
    }

    private void sweepExpired(long cutoff) {
        failuresByIp.values().forEach(failures -> prune(failures, cutoff));
        failuresByIp.entrySet().removeIf(entry -> entry.getValue().isEmpty());
    }
}
