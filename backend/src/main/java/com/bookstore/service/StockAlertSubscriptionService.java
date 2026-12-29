package com.bookstore.service;

import com.bookstore.common.BusinessException;
import com.bookstore.common.PageResponse;
import com.bookstore.domain.BookEntity;
import com.bookstore.domain.StockAlertSubscriptionEntity;
import com.bookstore.dto.StockAlertStatusDto;
import com.bookstore.dto.StockAlertSubscriptionDto;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.StockAlertSubscriptionRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 缺货到货提醒订阅（第 17 张表 stock_alert_subscription）。
 * 所有目标 userId 均由调用方从登录会话 AuthContext 传入，服务绝不接受前端选择的他人 userId。
 * 库存与封面/书名实时查 book 表，不缓存不编造；删除图书的软引用失效行在读取列表时过滤并顺带清理。
 *
 * 触发与失败隔离（与 NotificationService / AdminAuditService 惯例一致）：
 * - 触发方法在调用方（AdminService）的库存更新事务内执行，只处理 notified_at IS NULL 的未通知订阅；
 * - 单条通知通过 NotificationService.sendStockArrivedNotification 的 REQUIRES_NEW 独立事务写入，
 *   写成功返回 true 才在当前事务把该行 notified_at 置为当前时间；写失败返回 false 不置位、不抛异常，
 *   不影响库存更新事务提交，也不影响后续其他订阅者继续收通知；
 * - notified_at 保留在订阅行上供「我的到货提醒」展示「已通知」；再次缺货后用户主动重新订阅才重置为 null。
 */
@Service
@Transactional
public class StockAlertSubscriptionService {
    private static final Logger log = LoggerFactory.getLogger(StockAlertSubscriptionService.class);

    public static final String IN_STOCK_CONFLICT_MESSAGE = "这本书现在有货，可以直接购买";
    private static final String BOOK_NOT_FOUND_MESSAGE = "图书不存在或已下架";

    private final StockAlertSubscriptionRepository subscriptionRepository;
    private final BookRepository bookRepository;
    private final NotificationService notificationService;
    private final Clock clock;

    public StockAlertSubscriptionService(StockAlertSubscriptionRepository subscriptionRepository,
                                         BookRepository bookRepository,
                                         NotificationService notificationService,
                                         Clock clock) {
        this.subscriptionRepository = subscriptionRepository;
        this.bookRepository = bookRepository;
        this.notificationService = notificationService;
        this.clock = clock;
    }

    /** 单本书订阅状态：userId 为空（匿名）直接返回 subscribed=false，不查订阅表也不报错。 */
    @Transactional(readOnly = true)
    public StockAlertStatusDto status(String userId, String bookId) {
        BookEntity book = requireBook(bookId);
        if (userId == null || userId.isBlank()) {
            return StockAlertStatusDto.unsubscribed(book.getId());
        }
        return subscriptionRepository.findByUserIdAndBookId(userId, book.getId())
                .map(row -> new StockAlertStatusDto(book.getId(), true,
                        row.getNotifiedAt() != null, row.getNotifiedAt(), row.getCreatedAt()))
                .orElseGet(() -> StockAlertStatusDto.unsubscribed(book.getId()));
    }

    /**
     * 订阅到货提醒：
     * 1) 书不存在 404；书有货（stock != null 且 stock > 0）抛 409「这本书现在有货，可以直接购买」，不建行；
     * 2) 无订阅行则新建（created_at=now，notified_at=null）；
     * 3) 已有未通知订阅（notified_at IS NULL）：严格幂等返回原行，不报错、不重复行、不改 created_at；
     * 4) 已有已通知订阅（notified_at 非空）且当前再次缺货：重置 notified_at=null 并更新 created_at=now，
     *    复用原唯一行重新进入「等待通知」。
     */
    public StockAlertSubscriptionDto subscribe(String userId, String bookId) {
        String uid = requireUserId(userId);
        BookEntity book = requireBook(bookId);
        Integer stock = book.getStock();
        if (stock != null && stock > 0) {
            throw BusinessException.conflict(IN_STOCK_CONFLICT_MESSAGE);
        }
        LocalDateTime now = now();
        Optional<StockAlertSubscriptionEntity> existing =
                subscriptionRepository.findByUserIdAndBookId(uid, book.getId());
        StockAlertSubscriptionEntity row;
        if (existing.isEmpty()) {
            row = new StockAlertSubscriptionEntity();
            row.setId(UUID.randomUUID().toString());
            row.setUserId(uid);
            row.setBookId(book.getId());
            row.setCreatedAt(now);
            row.setNotifiedAt(null);
            row = subscriptionRepository.save(row);
        } else {
            row = existing.get();
            if (row.getNotifiedAt() != null) {
                row.setNotifiedAt(null);
                row.setCreatedAt(now);
                row = subscriptionRepository.save(row);
            }
        }
        return StockAlertSubscriptionDto.of(row, book.getName(), book.getImage(), book.getStock());
    }

    /** 取消订阅：幂等，未订阅过也直接成功（不校验图书是否存在，与 FavoriteService.remove 一致）。 */
    public void unsubscribe(String userId, String bookId) {
        String uid = requireUserId(userId);
        if (bookId == null || bookId.isBlank()) {
            throw BusinessException.badRequest("图书 id 不能为空");
        }
        subscriptionRepository.findByUserIdAndBookId(uid, bookId)
                .ifPresent(subscriptionRepository::delete);
    }

    /**
     * 「我的到货提醒」服务端分页 + 关键词搜索（GET /api/profile/stock-alerts 新契约，与收藏分页同一口径）：
     * - page/size 钳制与收藏一致（page≥1、size 1~50），非数字在控制器绑定阶段 400 人话；
     * - q trim 后非空才生效：小写 + escapeLike 转义（!/%/_，与收藏/订单搜索同口径）拼 %pattern%，
     *   按书名/作者不区分大小写模糊匹配；空=不筛选；
     * - 筛选/排序（created_at desc, id desc）/分页全在数据库层（仓储 EXISTS JOIN 图书表），
     *   totalElements 为筛选后条数；本页图书一次批量取回组装实时书名/封面/库存，无 N+1；
     * - 读取前先清理失效行（图书已删除），失效行不进列表与 total，不返回幽灵书。
     */
    @Transactional
    public PageResponse<StockAlertSubscriptionDto> listPage(String userId, int page, int size, String q) {
        String uid = requireUserId(userId);
        int safePage = Math.max(1, page);
        int safeSize = Math.min(50, Math.max(1, size));
        subscriptionRepository.deleteStaleByUserId(uid);
        String keyword = q == null ? "" : q.trim();
        String pattern = keyword.isEmpty() ? null
                : "%" + escapeLike(keyword.toLowerCase(Locale.ROOT)) + "%";
        Page<StockAlertSubscriptionEntity> result = subscriptionRepository.findPageByUserId(uid,
                pattern != null, pattern, PageRequest.of(safePage - 1, safeSize));
        List<StockAlertSubscriptionEntity> rows = result.getContent();
        Map<String, BookEntity> booksById = bookRepository
                .findAllById(rows.stream().map(StockAlertSubscriptionEntity::getBookId).toList())
                .stream().collect(Collectors.toMap(BookEntity::getId, Function.identity()));
        List<StockAlertSubscriptionDto> items = new ArrayList<>(rows.size());
        for (StockAlertSubscriptionEntity row : rows) {
            BookEntity book = booksById.get(row.getBookId());
            if (book == null) {
                // 理论上已被 EXISTS + 清理挡住；并发删书时跳过该行，不 500、不返回幽灵书。
                continue;
            }
            items.add(StockAlertSubscriptionDto.of(row, book.getName(), book.getImage(), book.getStock()));
        }
        return PageResponse.of(items, safePage, safeSize, result.getTotalElements());
    }

    /** LIKE 通配符字面转义（转义符 '!'），与 FavoriteService.escapeLike 同一口径，防止 %/_/! 通配注入。 */
    private static String escapeLike(String value) {
        return value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    /**
     * 库存变动后的到货触发（由 AdminService 在库存写事务内调用）：
     * 仅当库存从非正/未知（null 或 <=0）变为 >0 时触发；有货变更多（oldStock>0 且 newStock>0）、
     * 缺货仍缺货（newStock<=0）均直接返回，绝不发通知。已通知过的订阅（notified_at 非空）也不会重发。
     */
    @Transactional
    public void notifyStockArrivedOnRestock(BookEntity book, Integer oldStock) {
        if (book == null) return;
        Integer newStock = book.getStock();
        if (newStock == null || newStock <= 0) return;
        if (oldStock != null && oldStock > 0) return;

        List<StockAlertSubscriptionEntity> pending =
                subscriptionRepository.findByBookIdAndNotifiedAtIsNullOrderByCreatedAtAscIdAsc(book.getId());
        if (pending.isEmpty()) return;

        LocalDateTime now = now();
        for (StockAlertSubscriptionEntity row : pending) {
            try {
                boolean sent = notificationService.sendStockArrivedNotification(row.getUserId(), book.getName());
                if (sent) {
                    row.setNotifiedAt(now);
                    subscriptionRepository.save(row);
                } else {
                    log.warn("到货通知未写入成功，保留未通知状态（notified_at 不置位）：subscriptionId={}", row.getId());
                }
            } catch (Exception e) {
                // 双保险：即使 NotificationService bean 自身抛异常，也不回滚外层库存更新，不阻塞其他订阅者
                log.warn("到货提醒处理异常（不影响库存更新与其他订阅者）：subscriptionId={}, error={}",
                        row.getId(), e.toString());
            }
        }
    }

    private BookEntity requireBook(String bookId) {
        if (bookId == null || bookId.isBlank()) {
            throw BusinessException.badRequest("图书 id 不能为空");
        }
        return bookRepository.findById(bookId)
                .orElseThrow(() -> BusinessException.notFound(BOOK_NOT_FOUND_MESSAGE));
    }

    private static String requireUserId(String userId) {
        if (userId == null || userId.isBlank()) {
            throw BusinessException.unauthorized("请先登录后再操作");
        }
        return userId;
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }
}
