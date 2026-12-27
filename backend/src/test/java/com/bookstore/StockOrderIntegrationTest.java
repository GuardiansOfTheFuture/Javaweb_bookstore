package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bookstore.common.BusinessException;
import com.bookstore.domain.BookEntity;
import com.bookstore.dto.CartDto;
import com.bookstore.dto.OrderDto;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CartItemRepository;
import com.bookstore.repository.OrderItemRepository;
import com.bookstore.repository.OrderRepository;
import com.bookstore.service.CartService;
import com.bookstore.service.OrderService;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/** Real transactional stock deduction and rollback checks on H2 demo data. */
@SpringBootTest
@ActiveProfiles("h2")
class StockOrderIntegrationTest {
    @Autowired private CartService cartService;
    @Autowired private OrderService orderService;
    @Autowired private BookRepository bookRepository;
    @Autowired private CartItemRepository cartItemRepository;
    @Autowired private OrderItemRepository orderItemRepository;
    @Autowired private OrderRepository orderRepository;

    private String token;
    private final List<String> createdOrderIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        token = "stock-order-test-" + UUID.randomUUID();
    }

    @AfterEach
    void tearDown() {
        cartItemRepository.deleteByCartToken(token);
        for (String orderId : createdOrderIds) {
            orderItemRepository.deleteAll(orderItemRepository.findByOrderIdOrderById(orderId));
            orderRepository.deleteById(orderId);
        }
        createdOrderIds.clear();
        setStock("demo-book-01", 12);
        setStock("demo-book-03", 5);
        setStock("demo-book-10", null);
    }

    private void setStock(String id, Integer stock) {
        BookEntity book = bookRepository.findById(id).orElseThrow();
        book.setStock(stock);
        bookRepository.save(book);
    }

    private int stockOf(String id) {
        return bookRepository.findById(id).orElseThrow().getStock();
    }

    @Test
    void deductsStockWithinSameTransactionOnCheckout() {
        cartService.addItem(token, "demo-book-01", 2);
        int before = stockOf("demo-book-01");

        OrderDto order = orderService.createOrder("demo-user-01", token);
        createdOrderIds.add(order.id());

        assertEquals(before - 2, stockOf("demo-book-01"), "stock deducted atomically");
        assertEquals(178.0, order.price(), 0.001);
        assertTrue(cartService.getCart(token).items().isEmpty());
    }

    @Test
    void insufficientStockRollsBackWholeOrderIncludingEarlierDeductions() {
        cartService.addItem(token, "demo-book-01", 1);
        cartService.addItem(token, "demo-book-03", 4);
        // 后台调低库存（模拟加购后才缺货），下单时前一本已扣减必须随整单回滚
        setStock("demo-book-03", 2);
        long ordersBefore = orderRepository.count();

        BusinessException ex = assertThrows(BusinessException.class,
                () -> orderService.createOrder("demo-user-01", token));
        assertEquals(400, ex.getStatus());
        assertTrue(ex.getMessage().contains("《算法导论》") && ex.getMessage().contains("库存不足"));

        assertEquals(12, stockOf("demo-book-01"), "earlier deduction rolled back");
        assertEquals(2, stockOf("demo-book-03"), "insufficient stock untouched");
        assertEquals(ordersBefore, orderRepository.count(), "no order created");
        assertEquals(2, cartService.getCart(token).items().size(), "cart kept for adjustment");
    }

    @Test
    void nullStockBookIsNeitherBlockedNorDeducted() {
        cartService.addItem(token, "demo-book-10", 3);

        OrderDto order = orderService.createOrder("demo-user-01", token);
        createdOrderIds.add(order.id());

        assertNull(bookRepository.findById("demo-book-10").orElseThrow().getStock());
        assertEquals(3 * 88.0, order.price(), 0.001);
    }

    @Test
    void outOfStockBookCannotBeAddedOrCheckedOut() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> cartService.addItem(token, "demo-book-06", 1));
        assertEquals(400, ex.getStatus());
        assertTrue(ex.getMessage().contains("缺货"));
    }

    @Test
    void cartWarnsWhenQuantityExceedsKnownStockAfterAdminChange() {
        cartService.addItem(token, "demo-book-01", 3);
        setStock("demo-book-01", 2);

        CartDto cart = cartService.getCart(token);
        assertEquals(1, cart.warnings().size());
        assertTrue(cart.warnings().get(0).contains("《深入理解计算机系统》")
                && cart.warnings().get(0).contains("库存只有 2 本"));

        assertThrows(BusinessException.class, () -> orderService.createOrder("demo-user-01", token));
        assertEquals(2, stockOf("demo-book-01"), "failed checkout does not oversell");
    }
}
