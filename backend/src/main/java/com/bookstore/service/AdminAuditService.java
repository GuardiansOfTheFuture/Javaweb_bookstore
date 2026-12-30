package com.bookstore.service;

import com.bookstore.common.BusinessException;
import com.bookstore.common.PageResponse;
import com.bookstore.config.AuthContext;
import com.bookstore.domain.AdminAuditLogEntity;
import com.bookstore.dto.AdminAuditLogDto;
import com.bookstore.repository.AdminAuditLogRepository;
import com.bookstore.security.AuthSession;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 后台操作审计：所有写操作只追加一行，后台可只读分页查询。
 *
 * 审计日志有保留期（默认 365 天，BOOKSTORE_ADMIN_AUDIT_RETENTION_DAYS 可调、小于 30 钳制为 30，
 * 没有关闭档）：写新审计成功后机会式清理超期行，防 admin_audit_log 只增不减；
 * 清理与写入故障隔离，清理失败只 warn、绝不影响已写入的审计行与后台业务。
 */
@Service
public class AdminAuditService {
    private static final Logger log = LoggerFactory.getLogger(AdminAuditService.class);
    private static final int MAX_SIZE = 100;
    /** 审计默认保留天数（一年）；下限 30 天为审计保护，误配更小也不能删近期审计。 */
    static final int DEFAULT_AUDIT_RETENTION_DAYS = 365;
    static final int MIN_AUDIT_RETENTION_DAYS = 30;

    private final AdminAuditLogRepository repository;
    /** 独立事务，确保审计写入与业务事务彻底隔离（见 record 注释）。 */
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final int auditRetentionDays;

    /** 兼容既有纯单元测试的 3 参构造（默认保留 365 天）；Spring 走下方 @Value 注入构造器。 */
    public AdminAuditService(AdminAuditLogRepository repository,
                             PlatformTransactionManager transactionManager, Clock clock) {
        this(repository, transactionManager, clock, DEFAULT_AUDIT_RETENTION_DAYS);
    }

    @Autowired
    public AdminAuditService(AdminAuditLogRepository repository,
                             PlatformTransactionManager transactionManager, Clock clock,
                             @Value("${bookstore.admin.audit-retention-days:365}")
                             int auditRetentionDays) {
        this.repository = repository;
        this.clock = clock;
        this.auditRetentionDays = Math.max(MIN_AUDIT_RETENTION_DAYS, auditRetentionDays);
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.transactionTemplate = template;
    }

    /**
     * 记录一次后台写操作。操作者用户名只从登录会话（AuthContext）取，绝不接受请求体传入。
     *
     * 取舍（README 亦说明）：审计属于旁路留痕，不能拖垮后台。
     * 1) 用 REQUIRES_NEW 的独立事务执行写入：即使外部还有业务事务，也不会与业务同事务提交，
     *    审计失败不会回滚已成功的业务操作；
     * 2) 整个 TransactionTemplate.execute（含提交）包在 try/catch 内，任何异常只打 warn 日志、
     *    不向上抛，接口照常返回 200，绝不因审计表故障让后台 500；
     * 3) 只记录书名/订单号/FAQ 问题摘要等关键信息，绝不写口令、令牌或密钥。
     */
    public void record(String action, String targetType, String targetId, String summary) {
        AuthSession session = AuthContext.current();
        if (session == null) {
            log.warn("后台审计跳过：没有登录会话（action={}）", action);
            return;
        }
        try {
            AdminAuditLogEntity entity = new AdminAuditLogEntity();
            entity.setId(UUID.randomUUID().toString());
            entity.setAdminUsername(limit(session.username(), 40));
            entity.setAction(limit(action, 40));
            entity.setTargetType(limit(targetType, 40));
            entity.setTargetId(targetId == null ? null : limit(targetId, 64));
            entity.setSummary(limit(summary == null ? "" : summary, 500));
            entity.setCreatedAt(LocalDateTime.now(clock));
            transactionTemplate.execute(status -> {
                repository.save(entity);
                return null;
            });
            cleanupExpired();
        } catch (Exception e) {
            log.warn("后台操作审计写入失败（不影响已成功的业务操作）：action={}, targetType={}, "
                    + "targetId={}, error={}", action, targetType, targetId, e.toString());
        }
    }

    /**
     * 保留期机会式清理：单独 REQUIRES_NEW 事务 + 单独 try/catch 只 warn，
     * 清理失败绝不回滚已写入的审计行、绝不拖垮后台业务。
     */
    private void cleanupExpired() {
        try {
            LocalDateTime cutoff = LocalDateTime.now(clock).minusDays(auditRetentionDays);
            transactionTemplate.execute(status -> repository.deleteExpiredBefore(cutoff));
        } catch (Exception e) {
            log.warn("后台审计保留期清理失败（不影响已写入的审计行）：error={}", e.toString());
        }
    }

    /**
     * 只读分页查询：created_at 倒序（同秒按 id 稳定），可按 action 精确过滤并叠加 q 关键词模糊
     * （操作者/动作/对象类型/对象 id/摘要，不区分大小写，escapeLike 转义 !/%/_）。
     * page/size 与收藏/评价分页同口径钳制（page≥1、size 1~100），非数字才 400 人话；
     * 筛选/排序/分页全在数据库层，totalElements 为筛选后条数。
     */
    @Transactional(readOnly = true)
    public PageResponse<AdminAuditLogDto> query(String pageRaw, String sizeRaw, String action, String q) {
        int page = parsePage(pageRaw);
        int size = parseSize(sizeRaw);
        String filtered = action == null || action.isBlank() ? null : action.trim();
        if (filtered != null && filtered.length() > 40) {
            throw BusinessException.badRequest("动作过滤值过长，请检查后重试");
        }
        String keyword = q == null ? "" : q.trim();
        if (keyword.length() > 100) {
            throw BusinessException.badRequest("搜索关键词过长，请缩短后重试");
        }
        String pattern = keyword.isEmpty() ? null
                : "%" + escapeLike(keyword.toLowerCase(Locale.ROOT)) + "%";
        Page<AdminAuditLogEntity> result = repository.findPage(
                filtered != null, filtered, pattern != null, pattern,
                PageRequest.of(page - 1, size));
        return PageResponse.of(result.getContent().stream().map(AdminAuditLogDto::from).toList(),
                page, size, result.getTotalElements());
    }

    private static int parsePage(String raw) {
        try {
            return Math.max(1, Integer.parseInt(raw == null ? "" : raw.trim()));
        } catch (NumberFormatException e) {
            throw BusinessException.badRequest("页码必须是大于等于 1 的整数，请检查后重试");
        }
    }

    private static int parseSize(String raw) {
        try {
            int value = Integer.parseInt(raw == null ? "" : raw.trim());
            return Math.min(MAX_SIZE, Math.max(1, value));
        } catch (NumberFormatException e) {
            throw BusinessException.badRequest("每页条数必须是 1 到 100 之间的整数，请检查后重试");
        }
    }

    /** LIKE 通配符字面转义（转义符 '!'），与 FavoriteService.escapeLike 同一口径，防止 %/_/! 通配注入。 */
    private static String escapeLike(String value) {
        return value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    /** 按列宽截断，避免摘要/对象 id 超长触发数据库写入异常（进而走 warn 分支）。 */
    private static String limit(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
