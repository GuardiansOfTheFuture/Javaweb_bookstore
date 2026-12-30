package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bookstore.domain.CartItemEntity;
import com.bookstore.dto.CartDto;
import com.bookstore.repository.CartItemRepository;
import com.bookstore.service.CartService;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

/**
 * 废弃购物车全局机会式清理（真实 H2）：整车 max(updatedAt) 超 7 天才删，
 * 活跃车旧行保留、边界严格早于才删、加购触发后当前车完好。
 */
@SpringBootTest
@ActiveProfiles("h2")
class CartAbandonedCleanupTest {
    @Autowired private CartService cartService;
    @Autowired private CartItemRepository cartItemRepository;

    private final String abandonedToken = "test-abandoned-" + UUID.randomUUID();
    private final String activeToken = "test-active-" + UUID.randomUUID();
    private final String boundaryToken = "test-boundary-" + UUID.randomUUID();
    private String currentToken;

    @AfterEach
    void tearDown() {
        cartItemRepository.deleteByCartToken(abandonedToken);
        cartItemRepository.deleteByCartToken(activeToken);
        cartItemRepository.deleteByCartToken(boundaryToken);
        if (currentToken != null) {
            cartItemRepository.deleteByCartToken(currentToken);
        }
    }

    private void seed(String token, String bookId, LocalDateTime updatedAt) {
        CartItemEntity row = new CartItemEntity();
        row.setId(UUID.randomUUID().toString());
        row.setCartToken(token);
        row.setBookId(bookId);
        row.setQuantity(1);
        row.setCreatedAt(updatedAt);
        row.setUpdatedAt(updatedAt);
        cartItemRepository.save(row);
    }

    @Test
    void addItemPurgesAbandonedCartButKeepsActiveCartOldRowsAndCurrentCart() {
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Shanghai"));
        // 废弃车：整车最近更新在 8 天前，访客永不回来
        seed(abandonedToken, "demo-book-01", now.minusDays(8));
        seed(abandonedToken, "demo-book-02", now.minusDays(9));
        // 活跃车：一行 8 天前旧书 + 一行昨天更新，整车未过期，旧行必须保留
        seed(activeToken, "demo-book-01", now.minusDays(8));
        seed(activeToken, "demo-book-02", now.minusDays(1));

        CartDto cart = cartService.addItem(null, "demo-book-02", 1);
        currentToken = cart.cartToken();

        assertTrue(cartItemRepository.findByCartTokenOrderByCreatedAtAscIdAsc(abandonedToken).isEmpty(),
                "废弃车应被全局清理");
        assertEquals(2, cartItemRepository.findByCartTokenOrderByCreatedAtAscIdAsc(activeToken).size(),
                "活跃车旧行不得逐条误删");
        assertEquals(1, cart.items().size(), "当前车完好");
        assertEquals(1, cartItemRepository.findByCartTokenOrderByCreatedAtAscIdAsc(currentToken).size());
    }

    @Test
    @Transactional
    void boundaryRowExactlyAtCutoffIsKeptAndStrictlyEarlierIsDeleted() {
        LocalDateTime cutoff = LocalDateTime.of(2026, 12, 23, 12, 0);
        seed(boundaryToken, "demo-book-01", cutoff);
        int purged = cartItemRepository.deleteAbandonedCarts("someone-else", cutoff);
        assertEquals(0, purged, "恰好等于 cutoff 不删（与 isExpired 的 > TTL 一致）");
        assertEquals(1, cartItemRepository.findByCartTokenOrderByCreatedAtAscIdAsc(boundaryToken).size());

        int purgedAfter = cartItemRepository.deleteAbandonedCarts("someone-else", cutoff.plusSeconds(1));
        assertEquals(1, purgedAfter, "严格早于 cutoff 才删");
    }
}
