package com.bookstore.service;

import com.bookstore.common.BusinessException;
import com.bookstore.common.Money;
import com.bookstore.domain.BookEntity;
import com.bookstore.domain.OrderEntity;
import com.bookstore.domain.NotificationType;
import com.bookstore.domain.OrderItemEntity;
import com.bookstore.domain.OrderStatus;
import com.bookstore.domain.UserEntity;
import com.bookstore.dto.OrderDto;
import com.bookstore.dto.OrderDto.OrderItemDto;
import com.bookstore.dto.ShippingSnapshot;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.OrderItemRepository;
import com.bookstore.repository.OrderRepository;
import com.bookstore.repository.UserRepository;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderService {
    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final CartService cartService;
    private final BookRepository bookRepository;
    private final UserRepository userRepository;
    /** 站内通知发送器：独立事务 + 失败只 warn，绝不回滚订单主流程；旧单测 5 参构造时为 null。 */
    private final NotificationService notificationService;

    /** 兼容既有纯 Mockito 单测的 5 参构造（不发送通知，测试不依赖通知副作用）。 */
    public OrderService(OrderRepository orderRepository, OrderItemRepository orderItemRepository,
                        CartService cartService, BookRepository bookRepository,
                        UserRepository userRepository) {
        this(orderRepository, orderItemRepository, cartService, bookRepository, userRepository, null);
    }

    @Autowired
    public OrderService(OrderRepository orderRepository, OrderItemRepository orderItemRepository,
                        CartService cartService, BookRepository bookRepository,
                        UserRepository userRepository, NotificationService notificationService) {
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.cartService = cartService;
        this.bookRepository = bookRepository;
        this.userRepository = userRepository;
        this.notificationService = notificationService;
    }

    /** 旧下单入口（不指定收货地址）：保持原有调用方与测试不变，snapshot 为 null。 */
    @Transactional
    public OrderDto createOrder(String userId, String cartToken) {
        return createOrder(userId, cartToken, null);
    }

    /**
     * Creates an order in state=false (待发货); prices are recomputed from the book table.
     * snapshot 是下单前解析好的收货文本快照（由 AddressService 在订单事务之外只读解析，
     * 非法 addressId 时整单不创建）；为 null 时不写快照列，兼容旧调用方。
     * 库存原子校验 / 扣减 / 整单回滚逻辑完全沿用原实现。
     */
    @Transactional
    public OrderDto createOrder(String userId, String cartToken, ShippingSnapshot snapshot) {
        Map<String, Integer> quantities = cartToken == null ? Map.of() : cartService.snapshot(cartToken);
        if (quantities.isEmpty()) {
            throw BusinessException.badRequest("购物车是空的，请先挑选图书");
        }
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> BusinessException.unauthorized("请先登录后下单"));

        OrderEntity order = new OrderEntity();
        order.setId(UUID.randomUUID().toString());
        order.setOrdertime(LocalDateTime.now());
        order.applyStatus(OrderStatus.PENDING);
        order.setUser(user);
        if (snapshot != null) {
            order.setReceiverName(snapshot.receiverName());
            order.setReceiverPhone(snapshot.receiverPhone());
            order.setShippingAddress(snapshot.shippingAddress());
        }

        List<OrderItemEntity> items = new ArrayList<>();
        double total = 0.0;
        // 并发防超卖：对 stock != null 的书使用单条条件 UPDATE（WHERE stock >= qty），
        // 依赖数据库行锁串行化；任一本库存不足抛 BusinessException，整个事务回滚
        // （含已扣减的其他书、订单与订单项、购物车清理）。stock == null 不拦截不扣减。
        for (Map.Entry<String, Integer> entry : quantities.entrySet()) {
            BookEntity book = bookRepository.findById(entry.getKey())
                    .orElseThrow(() -> BusinessException.badRequest("购物车中有图书已下架，请刷新购物车"));
            int qty = entry.getValue();
            Integer stock = book.getStock();
            if (stock != null) {
                int deducted = bookRepository.deductStockIfSufficient(book.getId(), qty);
                if (deducted == 0) {
                    throw BusinessException.badRequest("《" + book.getName() + "》库存不足，"
                            + "当前库存 " + stock + " 本，无法购买 " + qty + " 本，请调整数量后重试");
                }
            }
            double subtotal = Money.subtotal(book.getPrice(), qty);
            OrderItemEntity item = new OrderItemEntity();
            item.setId(UUID.randomUUID().toString());
            item.setQuantity(qty);
            item.setPrice(subtotal);
            item.setBook(book);
            item.setOrder(order);
            items.add(item);
            total = Money.round2(total + subtotal);
        }
        order.setPrice(total);
        orderRepository.save(order);
        orderItemRepository.saveAll(items);
        cartService.clear(cartToken);
        // 只有下单真正成功落库才产生 ORDER_CREATED（库存不足/参数异常在前面已抛出，不会走到这里）
        notifyOrderEvent(user.getId(), NotificationType.ORDER_CREATED, order.getId());
        return toDto(order, items);
    }

    @Transactional(readOnly = true)
    public List<OrderDto> listMyOrders(String userId) {
        return orderRepository.findByUser_IdOrderByOrdertimeDesc(userId).stream()
                .map(order -> toDto(order, orderItemRepository.findByOrderIdOrderById(order.getId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public OrderDto getOrderForUser(String orderId, String userId, boolean admin) {
        OrderEntity order = orderRepository.findById(orderId)
                .orElseThrow(() -> BusinessException.notFound("订单不存在"));
        if (!admin && !userId.equals(order.getUserId())) {
            throw BusinessException.forbidden("只能查看自己的订单");
        }
        return toDto(order, orderItemRepository.findByOrderIdOrderById(orderId));
    }

    @Transactional(readOnly = true)
    public List<OrderDto> listAdminOrders(Boolean state) {
        return listAdminOrders(state, null);
    }

    /**
     * 后台订单筛选：status 优先（非法值 400 人话）；兼容旧 state 参数但语义修正——
     * state=false 只查 PENDING（不混入已取消），state=true 查 SHIPPED + COMPLETED。
     */
    @Transactional(readOnly = true)
    public List<OrderDto> listAdminOrders(Boolean state, String status) {
        OrderStatus requested = OrderStatus.parseFilter(status);
        List<OrderEntity> orders;
        if (requested != null) {
            orders = orderRepository.findByStatusOrderByOrdertimeDesc(requested.name());
        } else if (state == null) {
            orders = orderRepository.findAllByOrderByOrdertimeDesc();
        } else if (state) {
            orders = orderRepository.findByStatusInOrderByOrdertimeDesc(
                    List.of(OrderStatus.SHIPPED.name(), OrderStatus.COMPLETED.name()));
        } else {
            orders = orderRepository.findByStatusOrderByOrdertimeDesc(OrderStatus.PENDING.name());
        }
        return orders.stream()
                .map(order -> toDto(order, orderItemRepository.findByOrderIdOrderById(order.getId())))
                .toList();
    }

    /** 后台发货：仅 PENDING → SHIPPED（写 shipped_at、state=true）；已 SHIPPED 幂等不改时间；其余 409。 */
    @Transactional
    public OrderDto confirmOrder(String orderId) {
        OrderEntity order = orderRepository.findById(orderId)
                .orElseThrow(() -> BusinessException.notFound("订单不存在"));
        OrderStatus current = order.resolvedStatus();
        if (current == OrderStatus.SHIPPED) {
            return toDto(order, orderItemRepository.findByOrderIdOrderById(orderId));
        }
        if (current != OrderStatus.PENDING) {
            throw BusinessException.conflict(shipConflictMessage(current));
        }
        int updated = orderRepository.shipIfPending(orderId, LocalDateTime.now());
        if (updated == 0) {
            OrderEntity fresh = orderRepository.findById(orderId)
                    .orElseThrow(() -> BusinessException.notFound("订单不存在"));
            OrderStatus latest = fresh.resolvedStatus();
            if (latest == OrderStatus.SHIPPED) {
                return toDto(fresh, orderItemRepository.findByOrderIdOrderById(orderId));
            }
            throw BusinessException.conflict(shipConflictMessage(latest));
        }
        OrderEntity fresh = orderRepository.findById(orderId)
                .orElseThrow(() -> BusinessException.notFound("订单不存在"));
        // 仅 shipIfPending 命中 1 行（真正 PENDING→SHIPPED）才通知；上面已 SHIPPED 幂等返回不发
        notifyOrderEvent(fresh.getUserId(), NotificationType.ORDER_SHIPPED, orderId);
        return toDto(fresh, orderItemRepository.findByOrderIdOrderById(orderId));
    }

    /**
     * 用户取消订单：只能取消本人订单（他人/不存在统一 404），未登录由控制器 @RequireAuth 拦截 401。
     * 仅 PENDING 可取消；已 CANCELLED 幂等返回（绝不重复回补）；SHIPPED/COMPLETED 返回 409 且库存不变。
     * 并发防双回补：先用条件 UPDATE（WHERE status='PENDING'）抢占流转，抢到（返回 1）才在同一事务内回补库存；
     * 抢不到（返回 0）重读最新状态——已取消则幂等返回，已发货/已完成则 409。
     */
    @Transactional
    public OrderDto cancelOrder(String orderId, String userId) {
        OrderEntity order = requireOwnedOrder(orderId, userId);
        OrderStatus current = order.resolvedStatus();
        if (current == OrderStatus.CANCELLED) {
            return toDto(order, orderItemRepository.findByOrderIdOrderById(orderId));
        }
        if (current != OrderStatus.PENDING) {
            throw BusinessException.conflict(cancelConflictMessage(current));
        }

        int updated = orderRepository.cancelIfPending(orderId, LocalDateTime.now());
        if (updated == 0) {
            OrderEntity fresh = orderRepository.findById(orderId)
                    .orElseThrow(() -> BusinessException.notFound(OWNERSHIP_MESSAGE));
            if (fresh.resolvedStatus() == OrderStatus.CANCELLED) {
                return toDto(fresh, orderItemRepository.findByOrderIdOrderById(orderId));
            }
            throw BusinessException.conflict(cancelConflictMessage(fresh.resolvedStatus()));
        }

        List<OrderItemEntity> items = orderItemRepository.findByOrderIdOrderById(orderId);
        for (OrderItemEntity item : items) {
            Integer qty = item.getQuantity();
            if (item.getBook() != null && qty != null && qty > 0) {
                // stock=null 或图书行不存在时 UPDATE 命中 0 行不动；同事务内要么全回补要么整体回滚。
                bookRepository.restoreStock(item.getBook().getId(), qty);
            }
        }
        OrderEntity fresh = orderRepository.findById(orderId)
                .orElseThrow(() -> BusinessException.notFound(OWNERSHIP_MESSAGE));
        // 仅 cancelIfPending 命中 1 行（真正 PENDING→CANCELLED）且库存回补完成才通知；重复取消在上面已幂等返回
        notifyOrderEvent(fresh.getUserId(), NotificationType.ORDER_CANCELLED, orderId);
        return toDto(fresh, items);
    }

    /** 用户确认收货：仅本人订单（他人/不存在 404）；仅 SHIPPED→COMPLETED 写 completed_at；已 COMPLETED 幂等；其余 409。 */
    @Transactional
    public OrderDto confirmReceipt(String orderId, String userId) {
        OrderEntity order = requireOwnedOrder(orderId, userId);
        OrderStatus current = order.resolvedStatus();
        if (current == OrderStatus.COMPLETED) {
            return toDto(order, orderItemRepository.findByOrderIdOrderById(orderId));
        }
        if (current != OrderStatus.SHIPPED) {
            throw BusinessException.conflict(receiptConflictMessage(current));
        }
        int updated = orderRepository.completeIfShipped(orderId, LocalDateTime.now());
        if (updated == 0) {
            OrderEntity fresh = orderRepository.findById(orderId)
                    .orElseThrow(() -> BusinessException.notFound(OWNERSHIP_MESSAGE));
            if (fresh.resolvedStatus() == OrderStatus.COMPLETED) {
                return toDto(fresh, orderItemRepository.findByOrderIdOrderById(orderId));
            }
            throw BusinessException.conflict(receiptConflictMessage(fresh.resolvedStatus()));
        }
        OrderEntity fresh = orderRepository.findById(orderId)
                .orElseThrow(() -> BusinessException.notFound(OWNERSHIP_MESSAGE));
        // 仅 completeIfShipped 命中 1 行（真正 SHIPPED→COMPLETED）才通知；已 COMPLETED 幂等返回在上面已返回
        notifyOrderEvent(fresh.getUserId(), NotificationType.ORDER_COMPLETED, orderId);
        return toDto(fresh, orderItemRepository.findByOrderIdOrderById(orderId));
    }

    /** 通知发送双保险：NotificationService 内部已吞异常打 warn，这里再兜一层（含单测 5 参构造 null）。 */
    private void notifyOrderEvent(String userId, NotificationType type, String orderId) {
        if (notificationService == null) {
            return;
        }
        try {
            notificationService.sendOrderNotification(userId, type, orderId);
        } catch (Exception e) {
            log.warn("订单状态通知发送异常（不影响订单结果）：type={}, orderId={}, error={}",
                    type, orderId, e.toString());
        }
    }

    private static final String OWNERSHIP_MESSAGE = "订单不存在或不属于你，请核对订单号";

    private OrderEntity requireOwnedOrder(String orderId, String userId) {
        OrderEntity order = orderRepository.findById(orderId)
                .orElseThrow(() -> BusinessException.notFound(OWNERSHIP_MESSAGE));
        if (userId == null || !userId.equals(order.getUserId())) {
            throw BusinessException.notFound(OWNERSHIP_MESSAGE);
        }
        return order;
    }

    private String cancelConflictMessage(OrderStatus status) {
        return switch (status) {
            case SHIPPED -> "订单已发货，不能取消；如有问题请联系店主处理";
            case COMPLETED -> "订单已完成，不能取消";
            case CANCELLED -> "订单已取消";
            default -> "当前订单状态不允许取消，请刷新后重试";
        };
    }

    private String shipConflictMessage(OrderStatus status) {
        return switch (status) {
            case CANCELLED -> "订单已取消（库存已回补），不能确认发货";
            case COMPLETED -> "订单已完成（用户已确认收货），不能重复发货";
            default -> "当前订单状态不允许发货，请刷新后重试";
        };
    }

    private String receiptConflictMessage(OrderStatus status) {
        return switch (status) {
            case PENDING -> "订单还未发货，请等店主发货后再确认收货";
            case CANCELLED -> "订单已取消，无法确认收货";
            default -> "当前订单状态不允许确认收货，请刷新后重试";
        };
    }

    private OrderDto toDto(OrderEntity order, List<OrderItemEntity> items) {
        List<OrderItemDto> itemDtos = items.stream().map(item -> {
            BookEntity book = item.getBook();
            int qty = item.getQuantity() == null ? 0 : item.getQuantity();
            double subtotal = item.getPrice() == null ? 0.0 : item.getPrice();
            double unit = qty > 0 ? Money.round2(subtotal / qty) : 0.0;
            return new OrderItemDto(item.getId(), book == null ? null : book.getId(),
                    book == null ? "（图书已删除）" : book.getName(),
                    book == null ? "" : book.getAuthor(),
                    book == null ? null : book.getImage(),
                    unit, qty, subtotal);
        }).toList();
        OrderStatus status = order.resolvedStatus();
        boolean state = status.legacyStateValue();
        return new OrderDto(order.getId(), order.getOrdertime(), order.getPrice(),
                state, status.label(),
                order.getUserId(), order.getUser() == null ? "" : order.getUser().getUsername(),
                itemDtos, order.getReceiverName(), order.getReceiverPhone(), order.getShippingAddress(),
                status.name(), status.label(),
                order.getShippedAt(), order.getCompletedAt(), order.getCancelledAt());
    }
}
