package com.bookstore.service;

import com.bookstore.common.BusinessException;
import com.bookstore.common.Money;
import com.bookstore.domain.BookEntity;
import com.bookstore.domain.CartItemEntity;
import com.bookstore.dto.CartDto;
import com.bookstore.dto.CartDto.CartItemDto;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CartItemRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Server-side anonymous cart keyed by an opaque X-Cart-Token kept in localStorage.
 * Rows are persisted in cart_item (see CartItemEntity); no in-memory Map, so carts
 * survive backend restarts. All prices are always read live from the book table;
 * known stock (book.stock != null) is enforced on add/update and reported to the UI.
 * Stale rows whose book was deleted/unlisted are filtered out with a human-readable warning.
 * 购物车整体 7 天未更新即过期（以最近一行 updatedAt 为准）：查看/加购/改量/删除/复购合并/
 * 下单快照任一路径都会先清掉过期整车，旧书绝不被新操作「复活」带进新订单。
 * 访客加购后永不回来的废弃车由加购成功后机会式全局清理（整车 max(updatedAt)
 * 超过 7 天才删，活跃车旧行保留），防 cart_item 只增不减。
 */
@Service
@Transactional
public class CartService {
    private static final Logger log = LoggerFactory.getLogger(CartService.class);
    private static final long TTL_MS = 7L * 24 * 3600 * 1000;
    /** 购物车单书数量上限 99（包内共享给 OrderService.buyAgain 计算封顶余量）。 */
    static final int MAX_QUANTITY_PER_BOOK = 99;

    private final BookRepository bookRepository;
    private final CartItemRepository cartItemRepository;
    private final Clock clock;
    /** 废弃车全局清理的独立事务（REQUIRES_NEW）；纯单元测试构造传 null 时跳过清理。 */
    private final TransactionTemplate cleanupTransactionTemplate;

    /** 兼容既有纯单元测试；Spring 注入走下方带事务管理器的构造器。 */
    public CartService(BookRepository bookRepository, CartItemRepository cartItemRepository) {
        this(bookRepository, cartItemRepository, Clock.system(ZoneId.of("Asia/Shanghai")), null);
    }

    public CartService(BookRepository bookRepository, CartItemRepository cartItemRepository, Clock clock) {
        this(bookRepository, cartItemRepository, clock, null);
    }

    @Autowired
    public CartService(BookRepository bookRepository, CartItemRepository cartItemRepository, Clock clock,
                       PlatformTransactionManager transactionManager) {
        this.bookRepository = bookRepository;
        this.cartItemRepository = cartItemRepository;
        this.clock = clock;
        if (transactionManager == null) {
            this.cleanupTransactionTemplate = null;
        } else {
            TransactionTemplate template = new TransactionTemplate(transactionManager);
            template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            this.cleanupTransactionTemplate = template;
        }
    }

    public CartDto getCart(String token) {
        String effective = ensureToken(token);
        if (purgeIfExpired(effective)) {
            return CartDto.empty(effective);
        }
        List<CartItemEntity> rows = rowsOf(effective);
        if (rows.isEmpty()) {
            return CartDto.empty(effective);
        }
        return buildCart(effective, rows);
    }

    public CartDto addItem(String token, String bookId, int quantity) {
        if (quantity < 1 || quantity > MAX_QUANTITY_PER_BOOK) {
            throw BusinessException.badRequest("数量需在 1 到 99 之间");
        }
        BookEntity book = bookRepository.findById(bookId)
                .orElseThrow(() -> BusinessException.notFound("这本书不存在或已下架"));
        Integer stock = book.getStock();
        if (stock != null) {
            if (stock == 0) {
                throw BusinessException.badRequest("《" + book.getName() + "》暂时缺货，无法加入购物车");
            }
            if (quantity > stock) {
                throw BusinessException.badRequest("《" + book.getName() + "》库存只有 " + stock
                        + " 本，无法加入 " + quantity + " 本");
            }
        }
        String effective = ensureToken(token);
        // 校验已通过才清过期车：失败的加购不顺手删车；过期旧行先清掉再合并，旧书不复活。
        purgeIfExpired(effective);
        CartItemEntity row = cartItemRepository
                .findByCartTokenAndBookId(effective, book.getId()).orElse(null);
        int current = row == null ? 0 : row.getQuantity();
        int next = Math.min(MAX_QUANTITY_PER_BOOK, current + quantity);
        if (stock != null && next > stock) {
            throw BusinessException.badRequest("《" + book.getName() + "》库存只有 " + stock
                    + " 本，购物车中已有 " + current + " 本，无法再加入 " + quantity + " 本");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (row == null) {
            row = new CartItemEntity();
            row.setId(UUID.randomUUID().toString());
            row.setCartToken(effective);
            row.setBookId(book.getId());
            row.setCreatedAt(now);
        }
        row.setQuantity(next);
        row.setUpdatedAt(now);
        cartItemRepository.save(row);
        CartDto cart = buildCart(effective, rowsOf(effective));
        cleanupAbandonedCarts(effective, now);
        return cart;
    }

    /**
     * 废弃购物车机会式全局清理：加购成功后顺带删除整车 max(updatedAt) 严格早于
     * now-7 天（与 TTL_MS 同源）的废弃车，当前车无条件排除。单独 REQUIRES_NEW
     * 事务 + 单独 try/catch：清理失败只 warn，绝不回滚刚完成的加购。
     * 只记删除行数，不记 token。只读路径不触发，避免读操作带全局写。
     */
    private void cleanupAbandonedCarts(String currentToken, LocalDateTime now) {
        if (cleanupTransactionTemplate == null) {
            return;
        }
        try {
            LocalDateTime cutoff = now.minus(Duration.ofMillis(TTL_MS));
            Integer purged = cleanupTransactionTemplate.execute(
                    status -> cartItemRepository.deleteAbandonedCarts(currentToken, cutoff));
            if (purged != null && purged > 0) {
                log.info("废弃购物车清理：删除 {} 行整车超过 7 天未更新的购物车行", purged);
            }
        } catch (Exception e) {
            log.warn("废弃购物车清理失败（不影响本次加购）：error={}", e.toString());
        }
    }

    public CartDto updateItem(String token, String bookId, int quantity) {
        if (quantity < 0 || quantity > MAX_QUANTITY_PER_BOOK) {
            throw BusinessException.badRequest("数量需在 0 到 99 之间");
        }
        String effective = ensureToken(token);
        // 过期车先整车作废：改量不能让 7 天前的旧行复活，过期后按「行不存在」返回空车。
        purgeIfExpired(effective);
        CartItemEntity row = cartItemRepository
                .findByCartTokenAndBookId(effective, bookId).orElse(null);
        if (row == null) {
            return buildCart(effective, rowsOf(effective));
        }
        if (quantity == 0) {
            cartItemRepository.delete(row);
        } else {
            BookEntity book = bookRepository.findById(bookId).orElse(null);
            if (book == null) {
                cartItemRepository.delete(row);
                return buildCart(effective, rowsOf(effective));
            }
            Integer stock = book.getStock();
            if (stock != null && quantity > stock) {
                throw BusinessException.badRequest("《" + book.getName() + "》库存只有 " + stock
                        + " 本，无法设置为 " + quantity + " 本");
            }
            row.setQuantity(quantity);
            row.setUpdatedAt(LocalDateTime.now(clock));
            cartItemRepository.save(row);
        }
        return buildCart(effective, rowsOf(effective));
    }

    public CartDto removeItem(String token, String bookId) {
        String effective = ensureToken(token);
        purgeIfExpired(effective);
        cartItemRepository.findByCartTokenAndBookId(effective, bookId)
                .ifPresent(cartItemRepository::delete);
        return buildCart(effective, rowsOf(effective));
    }

    public CartDto clear(String token) {
        String effective = ensureToken(token);
        cartItemRepository.deleteByCartToken(effective);
        return CartDto.empty(effective);
    }

    /**
     * 一键复购内部合并写入口（仅供 OrderService.buyAgain 在同一事务内调用，不改变 addItem 抛异常口径）：
     * 把调用方已按库存算好的各书增量累加进指定购物车（同书累加而非覆盖），单书总量防御性封顶 99 且绝不削减已有数量；
     * increments 中 null/<=0 的项直接忽略。token 为空时生成新 token 并随返回的 CartDto 带回；全跳过（increments 全空）时
     * 不新增/修改任何购物车行（过期整车清理除外，与其他路径统一口径），只回传合并后的当前购物车快照。
     */
    @Transactional
    public CartDto addManyCapped(String token, Map<String, Integer> increments) {
        String effective = ensureToken(token);
        // 防御性统一口径：buyAgain 已先 snapshot 清过期，这里再清一次保证任何调用方都不合并进过期车。
        purgeIfExpired(effective);
        Map<String, Integer> clean = increments == null ? Map.of() : increments;
        LocalDateTime now = LocalDateTime.now(clock);
        for (Map.Entry<String, Integer> entry : clean.entrySet()) {
            String bookId = entry.getKey();
            Integer addQty = entry.getValue();
            if (bookId == null || addQty == null || addQty <= 0) {
                continue;
            }
            CartItemEntity row = cartItemRepository
                    .findByCartTokenAndBookId(effective, bookId).orElse(null);
            int current = row == null ? 0 : row.getQuantity();
            int next = Math.max(current, Math.min(MAX_QUANTITY_PER_BOOK, current + addQty));
            if (next <= 0) {
                continue;
            }
            if (row == null) {
                row = new CartItemEntity();
                row.setId(UUID.randomUUID().toString());
                row.setCartToken(effective);
                row.setBookId(bookId);
                row.setCreatedAt(now);
            }
            row.setQuantity(next);
            row.setUpdatedAt(now);
            cartItemRepository.save(row);
        }
        return buildCart(effective, rowsOf(effective));
    }

    /** Used by OrderService inside a transaction; returns a snapshot of line items. */
    @Transactional
    public Map<String, Integer> snapshot(String token) {
        if (token == null || token.isBlank()) {
            return Map.of();
        }
        String effective = token.trim();
        if (purgeIfExpired(effective)) {
            return Map.of();
        }
        List<CartItemEntity> rows = rowsOf(effective);
        if (rows.isEmpty()) {
            return Map.of();
        }
        Map<String, Integer> quantities = new LinkedHashMap<>();
        for (CartItemEntity row : rows) {
            quantities.put(row.getBookId(), row.getQuantity());
        }
        return quantities;
    }

    /**
     * 购物车 7 天过期统一收口：以整车最近一次 updatedAt 为准，超过 TTL 整车作废（不部分保留），
     * 返回是否已清理。所有读写路径（查看/加购/改量/删除/复购合并/下单快照）都先过这里，
     * 避免旧口径下只有查看与下单查过期、加购却把 7 天前的旧书复活进新订单。
     */
    private boolean purgeIfExpired(String token) {
        List<CartItemEntity> rows = rowsOf(token);
        if (rows.isEmpty() || !isExpired(rows)) {
            return false;
        }
        cartItemRepository.deleteByCartToken(token);
        return true;
    }

    private List<CartItemEntity> rowsOf(String token) {
        return cartItemRepository.findByCartTokenOrderByCreatedAtAscIdAsc(token);
    }

    private CartDto buildCart(String token, List<CartItemEntity> rows) {
        List<CartItemDto> items = new ArrayList<>();
        Set<String> warnings = new LinkedHashSet<>();
        double total = 0.0;
        int totalQty = 0;
        for (CartItemEntity row : rows) {
            BookEntity book = bookRepository.findById(row.getBookId()).orElse(null);
            if (book == null) {
                cartItemRepository.delete(row);
                warnings.add("购物车中有图书已下架或被删除，已自动移除，请刷新后确认。");
                continue;
            }
            int qty = row.getQuantity();
            if (book.getStock() != null && qty > book.getStock()) {
                warnings.add("《" + book.getName() + "》当前库存只有 " + book.getStock()
                        + " 本，购物车中为 " + qty + " 本，请调整数量后再下单。");
            }
            double subtotal = Money.subtotal(book.getPrice(), qty);
            items.add(new CartItemDto(book.getId(), book.getName(), book.getAuthor(),
                    book.getPrice(), book.getImage(), qty, subtotal, book.getStock()));
            total = Money.round2(total + subtotal);
            totalQty += qty;
        }
        return new CartDto(token, items, totalQty, total, List.copyOf(warnings));
    }

    private String ensureToken(String token) {
        return token == null || token.isBlank() ? UUID.randomUUID().toString() : token.trim();
    }

    private boolean isExpired(List<CartItemEntity> rows) {
        LocalDateTime latest = null;
        for (CartItemEntity row : rows) {
            LocalDateTime updated = row.getUpdatedAt();
            if (updated != null && (latest == null || updated.isAfter(latest))) {
                latest = updated;
            }
        }
        return latest != null
                && clock.millis() - latest.atZone(clock.getZone()).toInstant().toEpochMilli() > TTL_MS;
    }
}
