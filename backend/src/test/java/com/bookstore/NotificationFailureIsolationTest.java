package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bookstore.domain.BookEntity;
import com.bookstore.domain.NotificationType;
import com.bookstore.domain.OrderEntity;
import com.bookstore.domain.OrderStatus;
import com.bookstore.domain.UserEntity;
import com.bookstore.dto.OrderDto;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.OrderItemRepository;
import com.bookstore.repository.OrderRepository;
import com.bookstore.repository.UserNotificationRepository;
import com.bookstore.repository.UserRepository;
import com.bookstore.service.CartService;
import com.bookstore.service.NotificationService;
import com.bookstore.service.OrderService;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

/** 纯单元测试（不启 Spring）：证明通知表故障/发送异常绝不拖垮订单主流程。 */
class NotificationFailureIsolationTest {

    private PlatformTransactionManager stubTransactionManager() {
        PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
        when(tm.getTransaction(any(TransactionDefinition.class))).thenReturn(new SimpleTransactionStatus());
        return tm;
    }

    @Test
    void sendOrderNotificationSwallowsRepositoryFailureAndNeverThrows() {
        UserNotificationRepository repo = mock(UserNotificationRepository.class);
        when(repo.save(any())).thenThrow(new RuntimeException("simulated missing user_notification table"));
        NotificationService service = new NotificationService(repo, stubTransactionManager());

        assertDoesNotThrow(() -> service.sendOrderNotification(
                "u1", NotificationType.ORDER_CREATED, "order-failure-1"));
        assertDoesNotThrow(() -> service.sendOrderNotification(
                "u1", NotificationType.ORDER_SHIPPED, "order-failure-2"));
        assertDoesNotThrow(() -> service.sendOrderNotification(
                "u1", NotificationType.ORDER_COMPLETED, "order-failure-3"));
        assertDoesNotThrow(() -> service.sendOrderNotification(
                "u1", NotificationType.ORDER_CANCELLED, "order-failure-4"));

        // 空接收人直接跳过，不额外写库（前 4 次各尝试写入一次，共 4 次 save）
        assertDoesNotThrow(() -> service.sendOrderNotification(null, NotificationType.ORDER_CREATED, "o"));
        verify(repo, times(4)).save(any());
    }

    @Test
    void orderCreateAndCancelStillSucceedWhenNotificationServiceThrows() {
        OrderRepository orderRepo = mock(OrderRepository.class);
        OrderItemRepository orderItemRepo = mock(OrderItemRepository.class);
        BookRepository bookRepo = mock(BookRepository.class);
        UserRepository userRepo = mock(UserRepository.class);
        NotificationService failingNotifier = mock(NotificationService.class);

        doThrow(new RuntimeException("simulated notification outage"))
                .when(failingNotifier).sendOrderNotification(any(), any(), any());

        CartRepositoryStub cartStub = new CartRepositoryStub();
        CartService cartService = new CartService(bookRepo, cartStub.repository());
        OrderService orderService = new OrderService(orderRepo, orderItemRepo,
                cartService, bookRepo, userRepo, failingNotifier);

        BookEntity book = new BookEntity();
        book.setId("b1");
        book.setName("通知容错书");
        book.setAuthor("作者");
        book.setPrice(50.0);
        book.setStock(5);
        when(bookRepo.findById("b1")).thenReturn(Optional.of(book));
        when(bookRepo.deductStockIfSufficient("b1", 1)).thenReturn(1);

        UserEntity user = new UserEntity();
        user.setId("u1");
        user.setUsername("demo");
        when(userRepo.findById("u1")).thenReturn(Optional.of(user));
        when(orderRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(orderItemRepo.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));

        String cartToken = cartService.addItem(null, "b1", 1).cartToken();
        OrderDto created = assertDoesNotThrow(() -> orderService.createOrder("u1", cartToken));
        assertEquals("PENDING", created.status());
        verify(failingNotifier).sendOrderNotification(eq("u1"), eq(NotificationType.ORDER_CREATED), any());

        // 取消主流程也不受通知故障影响：库存回补照常执行，返回 CANCELLED
        OrderEntity pending = new OrderEntity();
        pending.setId(created.id());
        pending.setPrice(50.0);
        pending.applyStatus(OrderStatus.PENDING);
        pending.setUser(user);
        when(orderRepo.findById(created.id())).thenReturn(Optional.of(pending));
        when(orderRepo.cancelIfPending(eq(created.id()), any())).thenAnswer(inv -> {
            pending.applyStatus(OrderStatus.CANCELLED);
            return 1;
        });
        com.bookstore.domain.OrderItemEntity item = new com.bookstore.domain.OrderItemEntity();
        item.setId("item-1");
        item.setQuantity(1);
        item.setPrice(50.0);
        item.setBook(book);
        item.setOrder(pending);
        when(orderItemRepo.findByOrderIdOrderById(created.id())).thenReturn(java.util.List.of(item));
        when(bookRepo.restoreStock("b1", 1)).thenReturn(1);

        OrderDto cancelled = assertDoesNotThrow(() -> orderService.cancelOrder(created.id(), "u1"));
        assertEquals("CANCELLED", cancelled.status());
        verify(bookRepo).restoreStock("b1", 1);
        verify(failingNotifier).sendOrderNotification(eq("u1"), eq(NotificationType.ORDER_CANCELLED), eq(created.id()));
    }
}
