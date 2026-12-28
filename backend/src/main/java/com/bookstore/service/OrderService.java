package com.bookstore.service;

import com.bookstore.common.BusinessException;
import com.bookstore.common.Money;
import com.bookstore.domain.BookEntity;
import com.bookstore.domain.OrderEntity;
import com.bookstore.domain.OrderItemEntity;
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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderService {
    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final CartService cartService;
    private final BookRepository bookRepository;
    private final UserRepository userRepository;

    public OrderService(OrderRepository orderRepository, OrderItemRepository orderItemRepository,
                        CartService cartService, BookRepository bookRepository,
                        UserRepository userRepository) {
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.cartService = cartService;
        this.bookRepository = bookRepository;
        this.userRepository = userRepository;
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
        order.setState(false);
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
        List<OrderEntity> orders = state == null
                ? orderRepository.findAllByOrderByOrdertimeDesc()
                : orderRepository.findByStateOrderByOrdertimeDesc(state);
        return orders.stream()
                .map(order -> toDto(order, orderItemRepository.findByOrderIdOrderById(order.getId())))
                .toList();
    }

    @Transactional
    public OrderDto confirmOrder(String orderId) {
        OrderEntity order = orderRepository.findById(orderId)
                .orElseThrow(() -> BusinessException.notFound("订单不存在"));
        order.setState(true);
        orderRepository.save(order);
        return toDto(order, orderItemRepository.findByOrderIdOrderById(orderId));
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
        boolean state = Boolean.TRUE.equals(order.getState());
        return new OrderDto(order.getId(), order.getOrdertime(), order.getPrice(),
                state, state ? "已发货" : "待发货",
                order.getUserId(), order.getUser() == null ? "" : order.getUser().getUsername(),
                itemDtos, order.getReceiverName(), order.getReceiverPhone(), order.getShippingAddress());
    }
}
