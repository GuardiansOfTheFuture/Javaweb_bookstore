package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bookstore.common.BusinessException;
import com.bookstore.dto.AdminRequests.BookRequest;
import com.bookstore.dto.CartDto;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CartItemRepository;
import com.bookstore.service.AdminService;
import com.bookstore.service.CartService;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/** Real H2 persistence checks: cart rows survive a new CartService instance / new query. */
@SpringBootTest
@ActiveProfiles("h2")
class CartPersistenceTest {
    @Autowired private BookRepository bookRepository;
    @Autowired private CartItemRepository cartItemRepository;
    @Autowired private AdminService adminService;

    private String createdBookId;

    @AfterEach
    void tearDown() {
        cartItemRepository.deleteAll();
        if (createdBookId != null) {
            bookRepository.deleteById(createdBookId);
            createdBookId = null;
        }
    }

    private CartService newService() {
        return new CartService(bookRepository, cartItemRepository);
    }

    @Test
    void cartSurvivesNewServiceInstanceAndNewQuery() {
        CartService writer = newService();
        CartDto saved = writer.addItem(null, "demo-book-02", 2);
        String token = saved.cartToken();

        CartService reader = newService();
        CartDto reloaded = reader.getCart(token);
        assertEquals(token, reloaded.cartToken());
        assertEquals(1, reloaded.items().size());
        assertEquals(2, reloaded.items().get(0).quantity());
        assertEquals(2 * 76.5, reloaded.totalPrice(), 0.001);
        assertEquals(8, reloaded.items().get(0).stock());
        assertTrue(reloaded.warnings().isEmpty());

        // 价格实时查库重算：改价后再次读取购物车按新价计算
        var book = bookRepository.findById("demo-book-02").orElseThrow();
        double oldPrice = book.getPrice();
        book.setPrice(80.0);
        bookRepository.save(book);
        try {
            assertEquals(160.0, reader.getCart(token).totalPrice(), 0.001);
        } finally {
            book.setPrice(oldPrice);
            bookRepository.save(book);
        }
    }

    @Test
    void updatesQuantitiesAndRemovesPersistedRows() {
        CartService service = newService();
        String token = service.addItem(null, "demo-book-03", 1).cartToken();

        CartDto updated = newService().updateItem(token, "demo-book-03", 3);
        assertEquals(3, updated.items().get(0).quantity());
        assertEquals(3 * 58.0, updated.totalPrice(), 0.001);

        updated = newService().updateItem(token, "demo-book-03", 0);
        assertTrue(updated.items().isEmpty());
        assertTrue(newService().getCart(token).items().isEmpty());

        newService().addItem(token, "demo-book-04", 2);
        assertTrue(newService().removeItem(token, "demo-book-04").items().isEmpty());
        newService().addItem(token, "demo-book-04", 1);
        assertTrue(newService().clear(token).items().isEmpty());
        assertTrue(newService().getCart(token).items().isEmpty());
    }

    @Test
    void filtersDeletedBookAndReturnsHumanWarning() {
        createdBookId = adminService.createBook(new BookRequest(
                "购物车删除测试书-" + UUID.randomUUID(), "演示作者", 30.0,
                null, "仅用于验证失效书处理", "demo-cat-tech", 4)).id();
        String token = newService().addItem(null, createdBookId, 1).cartToken();
        assertEquals(1, newService().getCart(token).items().size());

        // 后台删书同事务清理购物车依赖行：读购物车时已无残留行，不再产生失效 warning。
        adminService.deleteBook(createdBookId);
        createdBookId = null;

        CartDto afterDelete = newService().getCart(token);
        assertTrue(afterDelete.items().isEmpty());
        assertTrue(afterDelete.warnings().isEmpty(),
                "删书时已清理购物车行，不应再报失效 warning");
        assertTrue(cartItemRepository.findByCartTokenOrderByCreatedAtAscIdAsc(token).isEmpty(),
                "cart rows are cleaned up at book deletion");

        // 历史孤儿行兜底：绕过后台删书直接删图书行（模拟存量残留），
        // 读购物车仍过滤失效行、清理残留并给出人话 warning。
        createdBookId = adminService.createBook(new BookRequest(
                "购物车孤儿行测试书-" + UUID.randomUUID(), "演示作者", 30.0,
                null, "仅用于验证历史孤儿行处理", "demo-cat-tech", 4)).id();
        String orphanToken = newService().addItem(null, createdBookId, 1).cartToken();
        bookRepository.deleteById(createdBookId);
        createdBookId = null;

        CartDto afterOrphan = newService().getCart(orphanToken);
        assertTrue(afterOrphan.items().isEmpty());
        assertEquals(1, afterOrphan.warnings().size());
        assertTrue(afterOrphan.warnings().get(0).contains("已下架或被删除"));
        assertTrue(cartItemRepository.findByCartTokenOrderByCreatedAtAscIdAsc(orphanToken).isEmpty(),
                "stale cart rows are cleaned up on read");
    }

    @Test
    void enforcesKnownStockAndAllowsUnknownStock() {
        BusinessException tooMany = assertThrows(BusinessException.class,
                () -> newService().addItem(null, "demo-book-04", 4));
        assertTrue(tooMany.getMessage().contains("库存只有 3 本"));

        String token = newService().addItem(null, "demo-book-10", 5).cartToken();
        CartDto cart = newService().getCart(token);
        assertEquals(5, cart.items().get(0).quantity());
        assertNull(cart.items().get(0).stock());
        assertTrue(cart.warnings().isEmpty());
    }
}
