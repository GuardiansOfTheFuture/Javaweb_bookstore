package com.bookstore.security;

import com.bookstore.common.BusinessException;
import com.bookstore.domain.LoginAttemptEntity;
import com.bookstore.repository.LoginAttemptRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 登录失败限流：只按用户名计数，不依赖 IP（避免代理后误伤）。
 *
 * 阈值与锁定时长由 BOOKSTORE_LOGIN_MAX_FAILURES / BOOKSTORE_LOGIN_LOCK_MINUTES 配置；
 * 失败计数只在窗口内累积（BOOKSTORE_LOGIN_FAILURE_WINDOW_MINUTES，默认 30 分钟）：
 * 距上次失败超过窗口的旧计数作废，过期行在下一次失败时机会式清理，随机用户名
 * 试错留下的行不会在 login_attempt 里无限累积；仍在锁定期内的行绝不被清理误删。
 * 状态落库 login_attempt，服务重启不丢、多实例共享同一份状态。
 * 只存用户名 / 失败次数 / 锁定到期时间 / 最近失败时间，绝不存口令明文或哈希尝试值。
 *
 * 口径：用户名不存在与口令错误都由 AuthService 抛同一句「用户名或密码不正确」，
 * 本服务对两种失败一视同仁地计数，锁定提示也不含用户名，不泄露账号是否存在。
 */
@Service
public class LoginThrottleService {
    private static final Logger log = LoggerFactory.getLogger(LoginThrottleService.class);

    /** 失败计数窗口默认值（分钟）：旧 4 参构造器与未配置时共用，与 application.yml 默认一致。 */
    static final long DEFAULT_FAILURE_WINDOW_MINUTES = 30;

    private final LoginAttemptRepository repository;
    private final int maxFailures;
    private final Duration lockDuration;
    private final long failureWindowMinutes;
    private final Clock clock;

    @Autowired
    public LoginThrottleService(LoginAttemptRepository repository,
                                @Value("${bookstore.auth.login-max-failures:5}") int maxFailures,
                                @Value("${bookstore.auth.login-lock-minutes:15}") long lockMinutes,
                                @Value("${bookstore.auth.login-failure-window-minutes:30}")
                                long failureWindowMinutes,
                                Clock clock) {
        this.repository = repository;
        this.maxFailures = Math.max(1, maxFailures);
        this.lockDuration = Duration.ofMinutes(Math.max(1, lockMinutes));
        this.failureWindowMinutes = Math.max(1, failureWindowMinutes);
        this.clock = clock;
    }

    /** 兼容旧直接构造（单测等）：失败窗口取默认值 30 分钟。 */
    public LoginThrottleService(LoginAttemptRepository repository, int maxFailures,
                                long lockMinutes, Clock clock) {
        this(repository, maxFailures, lockMinutes, DEFAULT_FAILURE_WINDOW_MINUTES, clock);
    }

    /** 校验前调用：锁定期内（即使口令正确）一律拒绝，并返回大约还需等待的分钟数。 */
    @Transactional
    public void checkAllowed(String username) {
        LoginAttemptEntity row = repository.findById(key(username)).orElse(null);
        if (row == null || row.getLockedUntil() == null) {
            return;
        }
        LocalDateTime now = now();
        if (row.getLockedUntil().isAfter(now)) {
            long waitMinutes = Math.max(1,
                    (Duration.between(now, row.getLockedUntil()).getSeconds() + 59) / 60);
            throw BusinessException.unauthorized(
                    "登录失败次数过多，账号已临时锁定，请约 " + waitMinutes + " 分钟后再试");
        }
        // 锁定已到期：丢掉旧行，下次失败从 1 重新开始计数（不真等锁定时长）。
        repository.delete(row);
    }

    /** 登录失败（401）后累加；达到阈值即写入锁定到期时间。 */
    @Transactional
    public void onFailure(String username) {
        LocalDateTime now = now();
        // 机会式清理：删掉已出失败窗口且不在锁定期的旧行（本人旧行若已出窗口一并清掉，
        // 随后按新行从 1 计数——这正是窗口语义）；只记行数、不记用户名。
        int purged = repository.deleteStale(now.minusMinutes(failureWindowMinutes), now);
        if (purged > 0) {
            log.info("登录失败限流过期行清理：删除 {} 行超过 {} 分钟窗口的旧计数",
                    purged, failureWindowMinutes);
        }
        String key = key(username);
        LoginAttemptEntity row = repository.findById(key).orElse(null);
        if (row == null) {
            row = new LoginAttemptEntity();
            row.setUsername(key);
            row.setFailureCount(0);
            row.setCreatedAt(now);
        }
        if (row.getLockedUntil() != null) {
            if (row.getLockedUntil().isAfter(now)) {
                return; // 已在锁定期内，由 checkAllowed 拦截；防御性保护
            }
            row.setFailureCount(0);
            row.setLockedUntil(null);
        }
        int count = row.getFailureCount() + 1;
        row.setFailureCount(count);
        row.setLastFailedAt(now);
        row.setUpdatedAt(now);
        if (count >= maxFailures) {
            row.setLockedUntil(now.plus(lockDuration));
        }
        repository.save(row);
    }

    /** 登录成功清零该用户名的失败计数（直接删行，不留历史尝试值）。 */
    @Transactional
    public void onSuccess(String username) {
        repository.findById(key(username)).ifPresent(repository::delete);
    }

    private String key(String username) {
        return username == null ? "" : username.trim();
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }
}
