package com.bookstore.service;

import com.bookstore.common.BusinessException;
import com.bookstore.common.Money;
import com.bookstore.common.PageResponse;
import com.bookstore.domain.BookEntity;
import com.bookstore.domain.NotificationType;
import com.bookstore.domain.UserNotificationEntity;
import com.bookstore.dto.NotificationDto;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.UserNotificationRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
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
 * 站内通知中心：订单状态流转自动通知 + 本人分页/未读筛选/标记已读。
 * 通知接收人 userId 只由调用方从订单归属或登录会话传入；按 id 操作只用 findByIdAndUserId，
 * 他人通知与不存在统一 404「通知不存在或不属于你，请核对通知」，不泄露存在性。
 *
 * 已读通知有保留期（默认 180 天，BOOKSTORE_NOTIFICATION_READ_RETENTION_DAYS 可调、≤0 钳制为 1，
 * 没有关闭档）：发新通知成功后机会式清理接收人自己超期的已读行，未读永不删，
 * 防 user_notification 只增不减；清理与写入故障隔离，清理失败只 warn、绝不回滚已写入的通知。
 */
@Service
public class NotificationService {
    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);
    private static final int MAX_SIZE = 100;
    private static final String NOT_FOUND_MESSAGE = "通知不存在或不属于你，请核对通知";
    /** 已读通知默认保留天数；与既有限流/会话上限同口径，≤0 钳制为 1。 */
    static final int DEFAULT_READ_RETENTION_DAYS = 180;

    private final UserNotificationRepository repository;
    /** 可选：仅用于给到货/降价通知解析跳转 link（/books/{bookId}），旧 2/3 参构造传 null 时 link 为 null。 */
    private final BookRepository bookRepository;
    /** 通知写入使用独立事务（同 AdminAuditService），失败只 warn 不拖垮订单/补货主流程。 */
    private final TransactionTemplate notifyTransactionTemplate;
    private final Clock clock;
    private final int readRetentionDays;

    /** 兼容既有纯单元测试的 2 参构造；Spring 生产/集成环境走下方注入统一 Clock 与 BookRepository 的构造器。 */
    public NotificationService(UserNotificationRepository repository,
                               PlatformTransactionManager transactionManager) {
        this(repository, transactionManager, Clock.system(ZoneId.of("Asia/Shanghai")), null,
                DEFAULT_READ_RETENTION_DAYS);
    }

    public NotificationService(UserNotificationRepository repository,
                               PlatformTransactionManager transactionManager, Clock clock) {
        this(repository, transactionManager, clock, null, DEFAULT_READ_RETENTION_DAYS);
    }

    @Autowired
    public NotificationService(UserNotificationRepository repository,
                               PlatformTransactionManager transactionManager, Clock clock,
                               BookRepository bookRepository,
                               @Value("${bookstore.notification.read-retention-days:180}")
                               int readRetentionDays) {
        this.repository = repository;
        this.clock = clock;
        this.bookRepository = bookRepository;
        this.readRetentionDays = Math.max(1, readRetentionDays);
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.notifyTransactionTemplate = template;
    }

    /**
     * 已读保留期机会式清理：删接收人自己 coalesce(readAt, createdAt) 严格早于
     * now-保留期 的已读行，未读绝不删、他人行不动。单独 REQUIRES_NEW 事务 + 单独
     * try/catch：清理失败只 warn，绝不回滚刚写入的通知，也不改变到货通知的成功判定。
     */
    private void cleanupExpiredRead(String userId) {
        try {
            LocalDateTime cutoff = LocalDateTime.now(clock).minusDays(readRetentionDays);
            notifyTransactionTemplate.execute(status -> {
                repository.deleteExpiredReadByUserId(userId, cutoff);
                return null;
            });
        } catch (Exception e) {
            log.warn("已读通知保留期清理失败（不影响已写入的通知）：userId={}, error={}",
                    userId, e.toString());
        }
    }

    /**
     * 订单事件通知写入（仅由 OrderService 在真正发生下单/流转的分支调用）。
     *
     * 取舍（与 admin_audit_log 一致）：
     * 1) 用 REQUIRES_NEW 的独立 TransactionTemplate 写入：通知行与订单状态机解耦，通知表故障
     *    （如缺表、写入异常）不会让已扣库存/已流转的订单主事务回滚；
     * 2) user_id 与 related_order_id 均为软引用（无外键），内层事务只插 user_notification 一张表，
     *    不需要引用或锁定外层事务尚未提交的 orders 行，避免内外事务相互等锁；
     * 3) 整个 TransactionTemplate.execute（含提交）包在 try/catch (Exception) 内，任何异常只打 warn；
     * 4) 代价：独立事务先于外层提交，极端情况下若外层在通知提交后再回滚，可能残留一条对应通知
     *    （当前 OrderService 中通知均在所有库存/状态写入完成后的最后一步发送，且外层此后仅做内存 DTO 组装）。
     */
    public void sendOrderNotification(String userId, NotificationType type, String orderId) {
        if (userId == null || userId.isBlank() || type == null) {
            log.warn("站内通知跳过：接收人或类型为空（type={}, orderId={}）", type, orderId);
            return;
        }
        try {
            UserNotificationEntity entity = new UserNotificationEntity();
            entity.setId(UUID.randomUUID().toString());
            entity.setUserId(userId);
            entity.setType(type.name());
            entity.setTitle(type.title());
            entity.setContent(buildContent(type, orderId));
            entity.setRelatedOrderId(orderId);
            entity.setIsRead(false);
            entity.setCreatedAt(LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS));
            entity.setReadAt(null);
            notifyTransactionTemplate.execute(status -> {
                repository.save(entity);
                return null;
            });
            cleanupExpiredRead(userId);
        } catch (Exception e) {
            log.warn("站内通知写入失败（不影响已完成的订单操作）：type={}, orderId={}, error={}",
                    type, orderId, e.toString());
        }
    }

    /**
     * 到货通知写入（复用 user_notification 表，type=STOCK_ARRIVED，related_order_id=null）。
     * 与 sendOrderNotification 同为 REQUIRES_NEW 独立事务 + 全程 try/catch 吞异常；区别在于返回 boolean
     * 告诉调用方本次是否真正写入成功：写失败返回 false，调用方不置 notified_at，且绝不影响库存更新事务。
     * 文案只含真实书名与「已到货」及查看提示，不编造价格、折扣或时效。
     */
    public boolean sendStockArrivedNotification(String userId, String bookName) {
        if (userId == null || userId.isBlank() || bookName == null || bookName.isBlank()) {
            log.warn("到货通知跳过：接收人或书名为空（bookName={}）", bookName);
            return false;
        }
        try {
            UserNotificationEntity entity = new UserNotificationEntity();
            entity.setId(UUID.randomUUID().toString());
            entity.setUserId(userId);
            entity.setType(NotificationType.STOCK_ARRIVED.name());
            entity.setTitle(NotificationType.STOCK_ARRIVED.title());
            entity.setContent(buildStockArrivedContent(bookName));
            entity.setRelatedOrderId(null);
            entity.setIsRead(false);
            entity.setCreatedAt(LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS));
            entity.setReadAt(null);
            notifyTransactionTemplate.execute(status -> {
                repository.save(entity);
                return null;
            });
            cleanupExpiredRead(userId);
            return true;
        } catch (Exception e) {
            log.warn("到货通知写入失败（不影响库存更新）：bookName={}, error={}", bookName, e.toString());
            return false;
        }
    }

    /** 到货通知正文：含真实书名与「已到货」，bookName 用《》包裹供列表解析跳转 link。 */
    public static String buildStockArrivedContent(String bookName) {
        return "你订阅的《" + bookName + "》已到货，欢迎前往图书详情页查看当前库存并购买。";
    }

    /**
     * 收藏降价通知写入（复用 user_notification 表，type=PRICE_DROP，related_order_id=null）。
     * 与到货通知同构：REQUIRES_NEW 独立事务 + 全程 try/catch 吞异常，失败返回 false 且
     * 绝不影响后台改价事务。只在新价严格低于旧价时发送（调用方已判定，此处再兜底校验，
     * 两价先按 Money.round2 两位小数口径比较，防浮点尾差误报降价）；正文只含真实书名与
     * 真实旧价→新价，不编造折扣率、时效或促销话术。
     */
    public boolean sendPriceDropNotification(String userId, String bookName,
                                             double oldPrice, double newPrice) {
        if (userId == null || userId.isBlank() || bookName == null || bookName.isBlank()
                || Money.round2(newPrice)
                        >= Money.round2(oldPrice)) {
            log.warn("降价通知跳过：接收人/书名为空或新价未低于旧价（bookName={}, old={}, new={}）",
                    bookName, oldPrice, newPrice);
            return false;
        }
        try {
            UserNotificationEntity entity = new UserNotificationEntity();
            entity.setId(UUID.randomUUID().toString());
            entity.setUserId(userId);
            entity.setType(NotificationType.PRICE_DROP.name());
            entity.setTitle(NotificationType.PRICE_DROP.title());
            entity.setContent(buildPriceDropContent(bookName, oldPrice, newPrice));
            entity.setRelatedOrderId(null);
            entity.setIsRead(false);
            entity.setCreatedAt(LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS));
            entity.setReadAt(null);
            notifyTransactionTemplate.execute(status -> {
                repository.save(entity);
                return null;
            });
            cleanupExpiredRead(userId);
            return true;
        } catch (Exception e) {
            log.warn("降价通知写入失败（不影响改价）：bookName={}, error={}", bookName, e.toString());
            return false;
        }
    }

    /** 降价通知正文：含真实书名（《》包裹供列表解析跳转 link）与旧价→新价（两位小数）。 */
    public static String buildPriceDropContent(String bookName, double oldPrice, double newPrice) {
        return "你收藏的《" + bookName + "》已降价：¥"
                + String.format(Locale.ROOT, "%.2f", Money.round2(oldPrice))
                + " → ¥"
                + String.format(Locale.ROOT, "%.2f", Money.round2(newPrice))
                + "，欢迎前往图书详情页查看。";
    }

    /**
     * 本人通知分页列表：created_at 倒序（同刻 id 倒序兜底），unreadOnly 只看未读，
     * q 关键词对标题/正文/类型/关联订单 id 不区分大小写模糊匹配（trim + 小写 + escapeLike 转义，
     * 空=不筛选，超过 100 字 400 人话），两者可叠加；筛选/排序/分页全在数据库层，
     * totalElements 为筛选后条数。page/size 沿用既有口径（page≥1、size 1~100，越界/非数字 400 人话）。
     */
    @Transactional(readOnly = true)
    public PageResponse<NotificationDto> listMine(String userId, String pageRaw, String sizeRaw,
                                                  boolean unreadOnly, String q) {
        int page = parsePage(pageRaw);
        int size = parseSize(sizeRaw);
        String keyword = q == null ? "" : q.trim();
        if (keyword.length() > 100) {
            throw BusinessException.badRequest("搜索关键词过长，请缩短后重试");
        }
        String pattern = keyword.isEmpty() ? null
                : "%" + escapeLike(keyword.toLowerCase(Locale.ROOT)) + "%";
        Page<UserNotificationEntity> result = repository.findPage(
                userId, unreadOnly, pattern != null, pattern, PageRequest.of(page - 1, size));
        Map<String, String> bookIdByName = resolveArrivalBookIds(result.getContent());
        List<NotificationDto> items = result.getContent().stream()
                .map(row -> NotificationDto.from(row, arrivalLink(row, bookIdByName)))
                .toList();
        return PageResponse.of(items, page, size, result.getTotalElements());
    }

    @Transactional(readOnly = true)
    public long unreadCount(String userId) {
        return repository.countByUserIdAndIsRead(userId, false);
    }

    /** 标记单条已读：幂等，已读时原样返回且不修改首次 read_at。他人/不存在 404。 */
    @Transactional
    public NotificationDto markRead(String userId, String id) {
        UserNotificationEntity row = repository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> BusinessException.notFound(NOT_FOUND_MESSAGE));
        if (!Boolean.TRUE.equals(row.getIsRead())) {
            row.setIsRead(true);
            row.setReadAt(LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS));
            repository.save(row);
        }
        Map<String, String> bookIdByName = resolveArrivalBookIds(List.of(row));
        return NotificationDto.from(row, arrivalLink(row, bookIdByName));
    }

    /** 全部标记已读：只更新当前未读行，返回本次真正标记的条数。 */
    @Transactional
    public long markAllRead(String userId) {
        return repository.markAllUnreadAsRead(userId,
                LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS));
    }

    private static String buildContent(NotificationType type, String orderId) {
        String code = shortCode(orderId);
        return switch (type) {
            case ORDER_CREATED -> "订单号短码 #" + code + "：你的订单已提交成功，当前状态为「待发货」，店主发货后会再通知你。";
            case ORDER_SHIPPED -> "订单号短码 #" + code + "：你的订单已由店主发货，当前状态为「已发货」，收到图书后可在订单详情确认收货。";
            case ORDER_COMPLETED -> "订单号短码 #" + code + "：你已确认收货，当前状态为「已完成」，感谢惠顾，欢迎再次光临。";
            case ORDER_CANCELLED -> "订单号短码 #" + code + "：订单已取消，库存已回补，当前状态为「已取消」。";
            // 到货/降价通知走各自的 send 方法（无订单号），此处仅为 switch 穷尽性兜底
            case STOCK_ARRIVED -> "订阅图书已到货，欢迎前往图书详情页查看。";
            case PRICE_DROP -> "收藏图书已降价，欢迎前往图书详情页查看。";
        };
    }

    /**
     * 不改 user_notification 表结构的前提下给到货/降价通知补 link：
     * 从正文《书名》提取书名，一次 findByNameIn 批量查出真实 bookId（book.name 有唯一约束），
     * 图书已删除则查不到对应 id，link 返回 null（前端只标已读不跳转，不跳到错误页面）。
     */
    private Map<String, String> resolveArrivalBookIds(List<UserNotificationEntity> rows) {
        if (bookRepository == null || rows == null || rows.isEmpty()) return Map.of();
        Set<String> names = new HashSet<>();
        for (UserNotificationEntity row : rows) {
            if (row != null && isBookLinkType(row.getType())) {
                String name = extractBookName(row.getContent());
                if (name != null) names.add(name);
            }
        }
        if (names.isEmpty()) return Map.of();
        Map<String, String> byName = new HashMap<>();
        for (BookEntity book : bookRepository.findByNameIn(names)) {
            byName.putIfAbsent(book.getName(), book.getId());
        }
        return byName;
    }

    private static String arrivalLink(UserNotificationEntity row, Map<String, String> bookIdByName) {
        if (row == null || !isBookLinkType(row.getType())) return null;
        String bookName = extractBookName(row.getContent());
        String bookId = bookName == null ? null : bookIdByName.get(bookName);
        return bookId == null ? null : "/books/" + bookId;
    }

    /** 正文含《书名》、点击应跳图书详情的通知类型（到货提醒与收藏降价）。 */
    private static boolean isBookLinkType(String type) {
        return NotificationType.STOCK_ARRIVED.name().equals(type)
                || NotificationType.PRICE_DROP.name().equals(type);
    }

    private static String extractBookName(String content) {
        if (content == null) return null;
        int start = content.indexOf('《');
        int end = start < 0 ? -1 : content.indexOf('》', start + 1);
        if (start < 0 || end <= start + 1) return null;
        return content.substring(start + 1, end);
    }

    /** 订单号短码：取 UUID 前 8 位并转大写（不足 8 位原样使用）。 */
    public static String shortCode(String orderId) {
        if (orderId == null || orderId.isBlank()) {
            return "UNKNOWN";
        }
        String trimmed = orderId.trim();
        String shortId = trimmed.length() <= 8 ? trimmed : trimmed.substring(0, 8);
        return shortId.toUpperCase(java.util.Locale.ROOT);
    }

    /** LIKE 通配符字面转义（转义符 '!'），与审计日志 escapeLike 同一口径，防止 %/_/! 通配注入。 */
    private static String escapeLike(String value) {
        return value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    private static int parsePage(String raw) {
        try {
            int value = Integer.parseInt(raw == null ? "" : raw.trim());
            if (value < 1) {
                throw new NumberFormatException();
            }
            return value;
        } catch (NumberFormatException e) {
            throw BusinessException.badRequest("页码必须是大于等于 1 的整数，请检查后重试");
        }
    }

    private static int parseSize(String raw) {
        try {
            int value = Integer.parseInt(raw == null ? "" : raw.trim());
            if (value < 1 || value > MAX_SIZE) {
                throw new NumberFormatException();
            }
            return value;
        } catch (NumberFormatException e) {
            throw BusinessException.badRequest("每页条数必须是 1 到 100 之间的整数，请检查后重试");
        }
    }
}
