package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import com.bookstore.common.BusinessException;
import com.bookstore.domain.BookEntity;
import com.bookstore.domain.UserEntity;
import com.bookstore.dto.CartDto;
import com.bookstore.dto.OrderDto;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.OrderItemRepository;
import com.bookstore.repository.OrderRepository;
import com.bookstore.repository.UserRepository;
import com.bookstore.service.CartService;
import com.bookstore.service.OrderService;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {
    @Mock private OrderRepository orderRepository;
    @Mock private OrderItemRepository orderItemRepository;
    @Mock private BookRepository bookRepository;
    @Mock private UserRepository userRepository;

    private CartService cartService;
    private OrderService orderService;

    @BeforeEach
    void setUp() {
        cartService = new CartService(bookRepository);
        orderService = new OrderService(orderRepository, orderItemRepository,
                cartService, bookRepository, userRepository);
    }

    private BookEntity book(String id, double price) {
        BookEntity b = new BookEntity();
        b.setId(id);
        b.setName("书" + id);
        b.setAuthor("演示作者");
        b.setPrice(price);
        return b;
    }

    private UserEntity user(String id, String name) {
        UserEntity u = new UserEntity();
        u.setId(id);
        u.setUsername(name);
        return u;
    }

    @Test
    void createsPendingOrderWithRecomputedPricesAndClearsCart() {
        when(bookRepository.findById("b1")).thenReturn(Optional.of(book("b1", 89.0)));
        when(bookRepository.findById("b2")).thenReturn(Optional.of(book("b2", 58.0)));
        when(userRepository.findById("u1")).thenReturn(Optional.of(user("u1", "demo")));
        when(orderRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(orderItemRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));

        CartDto cart = cartService.addItem(null, "b1", 2);
        String token = cart.cartToken();
        cartService.addItem(token, "b2", 1);

        OrderDto order = orderService.createOrder("u1", token);
        assertFalse(order.state(), "new order is 待发货");
        assertEquals("待发货", order.stateLabel());
        assertEquals(2 * 89.0 + 58.0, order.price(), 0.001);
        assertEquals(2, order.items().size());
        assertEquals(178.0, order.items().stream()
                .filter(i -> "b1".equals(i.bookId())).findFirst().orElseThrow().subtotal(), 0.001);
        assertTrue(cartService.getCart(token).items().isEmpty(), "cart cleared after checkout");
    }

    @Test
    void rejectsEmptyCart() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> orderService.createOrder("u1", "no-such-cart"));
        assertEquals(400, ex.getStatus());
    }

    @Test
    void confirmOrderMarksShippedAndOwnershipIsEnforced() {
        var order = new com.bookstore.domain.OrderEntity();
        order.setId("o1");
        order.setPrice(79.0);
        order.setState(false);
        order.setUser(user("u1", "demo"));
        when(orderRepository.findById("o1")).thenReturn(Optional.of(order));
        when(orderRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(orderItemRepository.findByOrderIdOrderById("o1")).thenReturn(java.util.List.of());

        OrderDto confirmed = orderService.confirmOrder("o1");
        assertTrue(confirmed.state());
        assertEquals("已发货", confirmed.stateLabel());

        assertEquals("o1", orderService.getOrderForUser("o1", "u1", false).id());
        assertEquals(403, assertThrows(BusinessException.class,
                () -> orderService.getOrderForUser("o1", "other-user", false)).getStatus());
        assertEquals("o1", orderService.getOrderForUser("o1", "other-user", true).id());
    }
}
