package com.bookstore.service;

import com.bookstore.common.BusinessException;
import com.bookstore.common.Money;
import com.bookstore.common.PageResponse;
import com.bookstore.domain.BookEntity;
import com.bookstore.domain.OrderEntity;
import com.bookstore.domain.NotificationType;
import com.bookstore.domain.OrderItemEntity;
import com.bookstore.domain.OrderStatus;
import com.bookstore.domain.UserEntity;
import com.bookstore.dto.AdminRequests.ConfirmBatchRequest;
import com.bookstore.dto.BuyAgainDto;
import com.bookstore.dto.BuyAgainDto.BuyAgainItemDto;
import com.bookstore.dto.CartDto;
import com.bookstore.dto.OrderConfirmBatchDto;
import com.bookstore.dto.OrderDto;
import com.bookstore.dto.OrderDto.OrderItemDto;
import com.bookstore.dto.ShippingSnapshot;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.OrderItemRepository;
import com.bookstore.repository.OrderRepository;
import com.bookstore.repository.UserRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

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
    /** 幂等下单显式物理事务模板：null（纯 Mockito 旧单测）时直接同步执行，保持旧单测无 Spring 上下文行为。 */
    private final TransactionTemplate createTxTemplate;
    /**
     * 批量确认发货逐单独立事务模板（PROPAGATION_REQUIRES_NEW）：
     * confirmOrdersBatch 外层不加 @Transactional，且通过 TransactionTemplate 编程式开启事务，
     * 不依赖同类自调用 confirmOrder 的 @Transactional 代理（自调用会绕过代理导致无事务）；
     * 每笔订单一个独立物理事务，单笔提交后才处理下一笔，某单失败只回滚该单自己的事务。
     * 纯 Mockito 旧构造（transactionManager=null）时为 null，退化为同步直跑便于无上下文单测。
     */
    private final TransactionTemplate batchConfirmTxTemplate;
    private final Clock clock;
    /**
     * 优惠券核销/回退组件（可选 setter 注入）：旧单测直接 new OrderService 时为 null，
     * 不传 couponId 的普通下单与既有行为完全一致；Spring 容器总会注入。
     */
    private CouponService couponService;
    /**
     * 秒杀订单取消归还组件（可选 setter 注入，同 couponService 模式）：
     * 旧单测直接 new OrderService 时为 null，秒杀单取消回退旧行为回补图书库存；
     * Spring 容器总会注入，活动进行中库存与限购额度归还活动池。
     */
    private SeckillOrderCancelService seckillOrderCancelService;
    /**
     * 缺货到货提醒触发器（可选 setter 注入，同 couponService 模式）：
     * 旧单测直接 new OrderService 时为 null，取消回补不触发通知、行为不变；
     * Spring 容器总会注入，取消回补使图书由缺货变有货时通知订阅者。
     */
    private StockAlertSubscriptionService stockAlertSubscriptionService;

    private static final Pattern IDEMPOTENCY_KEY_PATTERN = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,63}");

    /** 兼容既有纯 Mockito 单测的 5 参构造（不发送通知，测试不依赖通知副作用）。 */
    public OrderService(OrderRepository orderRepository, OrderItemRepository orderItemRepository,
                        CartService cartService, BookRepository bookRepository,
                        UserRepository userRepository) {
        this(orderRepository, orderItemRepository, cartService, bookRepository, userRepository, null, null);
    }

    public OrderService(OrderRepository orderRepository, OrderItemRepository orderItemRepository,
                        CartService cartService, BookRepository bookRepository,
                        UserRepository userRepository, NotificationService notificationService) {
        this(orderRepository, orderItemRepository, cartService, bookRepository, userRepository,
                notificationService, null);
    }

    public OrderService(OrderRepository orderRepository, OrderItemRepository orderItemRepository,
                        CartService cartService, BookRepository bookRepository,
                        UserRepository userRepository, NotificationService notificationService,
                        PlatformTransactionManager transactionManager) {
        this(orderRepository, orderItemRepository, cartService, bookRepository, userRepository,
                notificationService, transactionManager, Clock.system(ZoneId.of("Asia/Shanghai")));
    }

    @Autowired
    public OrderService(OrderRepository orderRepository, OrderItemRepository orderItemRepository,
                        CartService cartService, BookRepository bookRepository,
                        UserRepository userRepository, NotificationService notificationService,
                        PlatformTransactionManager transactionManager, Clock clock) {
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.cartService = cartService;
        this.bookRepository = bookRepository;
        this.userRepository = userRepository;
        this.notificationService = notificationService;
        this.createTxTemplate = transactionManager == null ? null : new TransactionTemplate(transactionManager);
        TransactionTemplate batchTemplate = transactionManager == null ? null : new TransactionTemplate(transactionManager);
        if (batchTemplate != null) {
            batchTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        }
        this.batchConfirmTxTemplate = batchTemplate;
        this.clock = clock;
    }

    @Autowired(required = false)
    public void setCouponService(CouponService couponService) {
        this.couponService = couponService;
    }

    @Autowired(required = false)
    public void setSeckillOrderCancelService(SeckillOrderCancelService seckillOrderCancelService) {
        this.seckillOrderCancelService = seckillOrderCancelService;
    }

    @Autowired(required = false)
    public void setStockAlertSubscriptionService(
            StockAlertSubscriptionService stockAlertSubscriptionService) {
        this.stockAlertSubscriptionService = stockAlertSubscriptionService;
    }

    /**
     * 校验并规范化 Idempotency-Key：null 表示未带该头（旧流程兼容）；
     * 非 null 去首尾空白后须为 1-64 位 ASCII 字母/数字（开头必须是字母或数字）加 -_.: 字符，UUID 完全符合。
     * 超长、纯空白、含空格/中文/引号/控制字符一律 400 人话。
     */
    public static String normalizeIdempotencyKey(String raw) {
        if (raw == null) {
            return null;
        }
        String key = raw.trim();
        if (!IDEMPOTENCY_KEY_PATTERN.matcher(key).matches()) {
            throw BusinessException.badRequest(
                    "Idempotency-Key 格式不正确：需为 1-64 位字母、数字或 -_.: 字符且以字母或数字开头（建议使用 UUID）");
        }
        return key;
    }

    /** 买家备注最长字数（与 orders.buyer_remark varchar(200) 及前端 maxlength 同源）。 */
    public static final int BUYER_REMARK_MAX_LENGTH = 200;

    /**
     * 归一化买家下单备注：null/纯空白→null（未填）；trim 后存、内部换行保留；
     * trim 后超过 200 字抛人话 400，绝不静默截断（截断会让买家以为整段都传到了商家）。
     */
    public static String normalizeBuyerRemark(String raw) {
        if (raw == null) {
            return null;
        }
        String remark = raw.trim();
        if (remark.isEmpty()) {
            return null;
        }
        if (remark.length() > BUYER_REMARK_MAX_LENGTH) {
            throw BusinessException.badRequest("订单备注最多 " + BUYER_REMARK_MAX_LENGTH + " 字，请删减后再提交");
        }
        return remark;
    }

    /** 旧下单入口（不指定收货地址）：保持原有调用方与测试不变，snapshot 为 null。 */
    @Transactional
    public OrderDto createOrder(String userId, String cartToken) {
        return createOrder(userId, cartToken, null);
    }

    /**
     * 旧 3 参下单入口（不带幂等键）：保持原 @Transactional 事务与通知时机完全不变。
     */
    @Transactional
    public OrderDto createOrder(String userId, String cartToken, ShippingSnapshot snapshot) {
        return doCreateOrder(userId, cartToken, snapshot, null, null, true, null);
    }

    /**
     * 带 Idempotency-Key 的下单入口（方法本身不挂外层 @Transactional，内部用 TransactionTemplate 跑独立物理事务）：
     * 1) key 为空：同样走一次独立事务下单并在提交后发通知，行为与旧流程一致（无幂等记录可查）；
     * 2) 先按 (userId, key) 查首单：命中则做同键一致性检查后原样返回首单，绝不扣库存、绝不清购物车、绝不发通知；
     * 3) 未命中则在独立事务里扣库存 + 落订单（saveAndFlush 立即触发唯一约束校验）+ 订单项 + 清购物车，
     *    业务校验失败抛 BusinessException 整事务回滚（不占幂等键、不扣库存、不清购物车），提交后才发 ORDER_CREATED；
     * 4) 并发同键下唯一约束冲突抛 DataIntegrityViolationException：后到者事务已被整体回滚（库存/购物车已回滚恢复），
     *    此时先到者必已提交（InnoDB 唯一索引插入冲突在持锁方提交后才报错），重查首单并返回；查不到才给 409 可重试人话，绝不 500。
     */
    public OrderDto createOrder(String userId, String cartToken, ShippingSnapshot snapshot, String idempotencyKey) {
        return createOrder(userId, cartToken, snapshot, idempotencyKey, null);
    }

    /**
     * 带买家备注的下单入口：备注先归一化校验（超长 400，整单不创建、购物车与库存不受影响），
     * 其余幂等/事务口径与 4 参入口完全一致；同键重放返回首单原备注，新请求备注不改写首单。
     */
    public OrderDto createOrder(String userId, String cartToken, ShippingSnapshot snapshot,
                                String idempotencyKey, String buyerRemark) {
        return createOrder(userId, cartToken, snapshot, idempotencyKey, buyerRemark, null);
    }

    /**
     * 带优惠券的下单入口：couponId 必须属于本人且可用，金额在本事务内按券模板重算；
     * 券核销与订单写入同一数据库事务，任一步失败一起回滚；幂等重放直接返回首单、绝不二次核销。
     */
    public OrderDto createOrder(String userId, String cartToken, ShippingSnapshot snapshot,
                                String idempotencyKey, String buyerRemark, String couponId) {
        String remark = normalizeBuyerRemark(buyerRemark);
        String key = normalizeIdempotencyKey(idempotencyKey);
        String normalizedCouponId = couponId == null || couponId.isBlank() ? null : couponId.trim();
        if (key == null) {
            return runNewOrderInTx(userId, cartToken, snapshot, null, remark, normalizedCouponId);
        }
        Optional<OrderEntity> existing = orderRepository.findByUser_IdAndIdempotencyKey(userId, key);
        if (existing.isPresent()) {
            return replayExisting(userId, existing.get().getId(), cartToken, snapshot, normalizedCouponId);
        }
        try {
            return runNewOrderInTx(userId, cartToken, snapshot, key, remark, normalizedCouponId);
        } catch (DataIntegrityViolationException e) {
            Optional<OrderEntity> winner = orderRepository.findByUser_IdAndIdempotencyKey(userId, key);
            if (winner.isPresent()) {
                log.info("下单幂等键并发命中唯一约束，返回已存在订单：userId={}, orderId={}", userId, winner.get().getId());
                return replayExisting(userId, winner.get().getId(), cartToken, snapshot, normalizedCouponId);
            }
            throw BusinessException.conflict("相同幂等键的请求正在处理中，请稍后重试");
        }
    }

    private <T> T inTx(Supplier<T> supplier) {
        if (createTxTemplate == null) {
            return supplier.get();
        }
        return createTxTemplate.execute(status -> supplier.get());
    }

    private OrderDto runNewOrderInTx(String userId, String cartToken, ShippingSnapshot snapshot, String key,
                                     String buyerRemark, String couponId) {
        OrderDto created = inTx(() -> doCreateOrder(userId, cartToken, snapshot, key, buyerRemark, false, couponId));
        // 数据库事务已提交成功才发 ORDER_CREATED：下单回滚不会残留通知；重放路径根本不进这里
        notifyOrderEvent(userId, NotificationType.ORDER_CREATED, created.id());
        return created;
    }

    /**
     * 同键重放一致性口径（README「下单幂等键契约」）：
     * - 收货快照不一致 → 409；
     * - 当前购物车非空且商品数量映射与首单订单项不一致 → 409（首单成功已清空购物车，重放时购物车为空属正常重放，不算异体；
     *   即便重放者重新加购了完全相同商品，也只返回首单、绝不清空购物车或二次扣库存）；
     * - 优惠券不一致 → 409（首单未用券而本次带券、首单用了券而本次未带/换了另一张券；
     *   校验细节见 CouponService.verifyIdempotentReplayCoupon，含取消回退后模板比对）；
     * - 其余情况直接返回首单只读 DTO，无任何写副作用，绝不二次核销优惠券。
     */
    private OrderDto replayExisting(String userId, String orderId, String cartToken, ShippingSnapshot snapshot,
                                    String couponId) {
        return inTx(() -> {
            OrderEntity existing = orderRepository.findById(orderId)
                    .orElseThrow(() -> BusinessException.notFound("订单不存在"));
            String receiverName = snapshot == null ? null : snapshot.receiverName();
            String receiverPhone = snapshot == null ? null : snapshot.receiverPhone();
            String shippingAddress = snapshot == null ? null : snapshot.shippingAddress();
            if (!Objects.equals(existing.getReceiverName(), receiverName)
                    || !Objects.equals(existing.getReceiverPhone(), receiverPhone)
                    || !Objects.equals(existing.getShippingAddress(), shippingAddress)) {
                throw BusinessException.conflict(
                        "该幂等键已用于另一笔下单请求（收货信息与首次不一致），请查看原订单或使用新幂等键重新下单");
            }
            if (couponService != null) {
                couponService.verifyIdempotentReplayCoupon(userId, couponId, existing);
            } else if ((existing.getCouponId() == null) != (couponId == null)) {
                // 纯单测无 CouponService 时至少守住「用券与否」一致性，精确比对由 Spring 注入后执行
                throw BusinessException.conflict(
                        "该幂等键已用于另一笔下单请求（优惠券与首次不一致），请查看原订单或使用新幂等键重新下单");
            }
            List<OrderItemEntity> items = orderItemRepository.findByOrderIdOrderById(orderId);
            Map<String, Integer> currentCart = cartToken == null ? Map.of() : cartService.snapshot(cartToken);
            if (!currentCart.isEmpty()) {
                Map<String, Integer> originalItems = new LinkedHashMap<>();
                for (OrderItemEntity item : items) {
                    if (item.getBook() != null && item.getQuantity() != null) {
                        originalItems.merge(item.getBook().getId(), item.getQuantity(), Integer::sum);
                    }
                }
                if (!currentCart.equals(originalItems)) {
                    throw BusinessException.conflict(
                            "该幂等键已用于另一笔下单请求（购物车商品或数量与首次不一致），请查看原订单或使用新幂等键重新下单");
                }
            }
            return toDto(existing, items);
        });
    }

    private OrderDto doCreateOrder(String userId, String cartToken, ShippingSnapshot snapshot,
                                   String idempotencyKey, String buyerRemark, boolean notifyInsideTx,
                                   String couponId) {
        Map<String, Integer> quantities = cartToken == null ? Map.of() : cartService.snapshot(cartToken);
        if (quantities.isEmpty()) {
            throw BusinessException.badRequest("购物车是空的，请先挑选图书");
        }
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> BusinessException.unauthorized("请先登录后下单"));

        OrderEntity order = new OrderEntity();
        order.setId(UUID.randomUUID().toString());
        order.setOrdertime(LocalDateTime.now(clock));
        order.applyStatus(OrderStatus.PENDING);
        order.setUser(user);
        order.setIdempotencyKey(idempotencyKey);
        order.setBuyerRemark(buyerRemark);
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
        order.setSource("NORMAL");
        if (couponId != null) {
            if (couponService == null) {
                throw BusinessException.badRequest("优惠券服务暂不可用，请稍后重试或先不使用优惠券");
            }
            double discount = couponService.applyToOrder(userId, couponId, order, total);
            order.setPrice(Money.round2(Math.max(0.0, total - discount)));
        } else {
            order.setPrice(total);
        }
        if (idempotencyKey != null) {
            // 立即 flush：让 (user_id, idempotency_key) 唯一约束在本事务内、扣库存已执行之后、清购物车与提交之前立即校验
            orderRepository.saveAndFlush(order);
        } else {
            orderRepository.save(order);
        }
        orderItemRepository.saveAll(items);
        cartService.clear(cartToken);
        if (notifyInsideTx) {
            // 只有下单真正成功落库才产生 ORDER_CREATED（库存不足/参数异常在前面已抛出，不会走到这里）
            notifyOrderEvent(user.getId(), NotificationType.ORDER_CREATED, order.getId());
        }
        return toDto(order, items);
    }

    /**
     * 「我的订单」服务端分页 + 状态筛选 + 关键词搜索（GET /api/orders 新契约）：
     * - page/size 沿用 CatalogService.listBooks 既有钳制（page≥1、size 1~50），超限钳制不报错；
     *   非数字等非法值在控制器参数绑定阶段由统一异常处理返回人话 400；
     * - status 复用管理员筛选同一解析 OrderStatus.parseFilter（空=不筛选，大小写敏感的四态名，
     *   非法值 400 人话、不静默忽略）；历史行 status 为 null 时在仓储查询内按 state 推导归类
     *   （state=false/null→PENDING、state=true→SHIPPED，与 resolvedStatus 同口径）；
     * - q trim 后非空才生效：小写 + escapeLike 转义（!/%/_，与图书搜索同一口径）拼 %pattern%，
     *   匹配订单号或任一书名子串（仓储 EXISTS 子查询，一单多行同词只出现一次，total 同口径）；
     * - 筛选/排序/分页全在数据库层（ordertime 倒序 + id 倒序兜底），本页明细一次批量取数组装，无逐单 N+1；
     * - 响应复用图书列表 PageResponse（items/page/size/totalElements/totalPages），items 仍为完整 OrderDto。
     */
    @Transactional(readOnly = true)
    public PageResponse<OrderDto> listMyOrders(String userId, int page, int size, String status, String q) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(50, Math.max(1, size));
        OrderStatus requested = OrderStatus.parseFilter(status);
        String keyword = q == null ? "" : q.trim();
        String pattern = keyword.isEmpty() ? null
                : "%" + escapeLike(keyword.toLowerCase(Locale.ROOT)) + "%";
        Page<OrderEntity> result = orderRepository.findMyOrders(userId,
                requested != null, requested == null ? null : requested.name(),
                pattern != null, pattern,
                PageRequest.of(safePage - 1, safeSize));
        return PageResponse.of(toDtos(result.getContent()), safePage, safeSize, result.getTotalElements());
    }

    /**
     * 买家导出本人订单（GET /api/orders/export）：筛选口径与 listMyOrders 完全一致
     * （status 非法 400 人话、q 转义、历史行推导归类、ordertime 倒序），只查本人订单；
     * 不分页，最多取 EXPORT_MAX_ROWS + 1 行供控制器判定截断（仿后台导出）。
     */
    @Transactional(readOnly = true)
    public List<OrderDto> listMyOrdersForExport(String userId, String status, String q) {
        OrderStatus requested = OrderStatus.parseFilter(status);
        String keyword = q == null ? "" : q.trim();
        String pattern = keyword.isEmpty() ? null
                : "%" + escapeLike(keyword.toLowerCase(Locale.ROOT)) + "%";
        Page<OrderEntity> result = orderRepository.findMyOrders(userId,
                requested != null, requested == null ? null : requested.name(),
                pattern != null, pattern,
                PageRequest.of(0, OrderCsvExporter.EXPORT_MAX_ROWS + 1));
        return toDtos(result.getContent());
    }

    /** LIKE 通配符字面转义（转义符 '!'），与 BookSearchCustomImpl.escapeLike 同一口径，防止 %/_/! 通配注入。 */
    private static String escapeLike(String value) {
        return value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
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

    /**
     * 运营台订单服务端分页 + 状态筛选 + 关键词搜索（GET /api/admin/orders 新契约，与「我的订单」同一口径）：
     * - page/size 钳制与图书/我的订单一致（page≥1、size 1~50），非数字在控制器绑定阶段 400 人话；
     * - status 四态筛选复用 OrderStatus.parseFilter（非法含小写 400 人话）且优先于旧 state；
     *   旧 state 兼容语义保留：state=false 只含 PENDING、state=true 含 SHIPPED+COMPLETED；
     * - 历史 status=null（或非四态）行在仓储 JPQL 内按 state 推导归类（true→SHIPPED、false/null→PENDING，
     *   与 resolvedStatus 及我的订单同口径），status 与 state 两条路径都含推导行；
     * - q trim 后非空才生效：小写 + escapeLike 转义拼 %pattern%，匹配订单号、任一书名（EXISTS 子查询，
     *   一单多行只出现一次）或下单用户名子串，大小写不敏感；已删书不参与书名匹配、订单号/用户名仍可搜；
     * - 筛选/排序（ordertime 倒序 + id 倒序）/分页全在数据库层，count 与数据同 WHERE，本页明细批量组装无 N+1；
     * - 响应复用 PageResponse<OrderDto>，items 字段一个不少。管理员鉴权由控制器类级 @RequireAdmin 保证。
     * 注意统计口径：运营台数据概览（今日/累计订单、状态分布等）走独立的 AdminOverviewService 数据库层聚合，
     * 不依赖本分页列表，分页不会把概览数字算小（README 已写清）。
     */
    @Transactional(readOnly = true)
    public PageResponse<OrderDto> listAdminOrders(int page, int size, Boolean state, String status, String q) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(50, Math.max(1, size));
        AdminOrderFilter filter = adminOrderFilter(state, status, q);
        Page<OrderEntity> result = orderRepository.findAdminOrders(
                filter.hasFilter(), filter.statusNames(),
                filter.includeDerivedPending(), filter.includeDerivedShipped(),
                filter.pattern() != null, filter.pattern(),
                PageRequest.of(safePage - 1, safeSize));
        return PageResponse.of(toDtos(result.getContent()), safePage, safeSize, result.getTotalElements());
    }

    /**
     * 运营台订单 CSV 导出数据源：与分页列表同一筛选口径（status 优先、state 兼容含推导、q 三路匹配），
     * 不分页——一次最多取 EXPORT_MAX_ROWS + 1 单供控制器判断是否截断（保留既有截断与响应头行为），
     * 明细批量组装无逐单 N+1，导出字段仍为完整 OrderDto 不变。
     */
    @Transactional(readOnly = true)
    public List<OrderDto> listAdminOrdersForExport(Boolean state, String status, String q) {
        AdminOrderFilter filter = adminOrderFilter(state, status, q);
        List<OrderEntity> orders = orderRepository.findAdminOrdersForExport(
                filter.hasFilter(), filter.statusNames(),
                filter.includeDerivedPending(), filter.includeDerivedShipped(),
                filter.pattern() != null, filter.pattern(),
                PageRequest.of(0, OrderCsvExporter.EXPORT_MAX_ROWS + 1));
        return toDtos(orders);
    }

    /** 运营台订单筛选归一结果：有效状态集合 + 历史推导开关 + LIKE pattern（null=不搜关键词）。 */
    private record AdminOrderFilter(boolean hasFilter, List<String> statusNames,
                                    boolean includeDerivedPending, boolean includeDerivedShipped,
                                    String pattern) {}

    /**
     * 把 status/state/q 归一成仓储查询参数：status 非空优先（parseFilter 非法 400），
     * 否则 state=false→{PENDING}、state=true→{SHIPPED, COMPLETED}、均未给→不筛选；
     * 推导开关按集合是否含 PENDING/SHIPPED 给出；无筛选时 statusNames 传占位单元素避免空 IN。
     */
    private AdminOrderFilter adminOrderFilter(Boolean state, String status, String q) {
        OrderStatus requested = OrderStatus.parseFilter(status);
        List<String> statusNames;
        boolean hasFilter;
        if (requested != null) {
            statusNames = List.of(requested.name());
            hasFilter = true;
        } else if (state == null) {
            statusNames = List.of(OrderStatus.PENDING.name());
            hasFilter = false;
        } else if (state) {
            statusNames = List.of(OrderStatus.SHIPPED.name(), OrderStatus.COMPLETED.name());
            hasFilter = true;
        } else {
            statusNames = List.of(OrderStatus.PENDING.name());
            hasFilter = true;
        }
        String keyword = q == null ? "" : q.trim();
        String pattern = keyword.isEmpty() ? null
                : "%" + escapeLike(keyword.toLowerCase(Locale.ROOT)) + "%";
        return new AdminOrderFilter(hasFilter, statusNames,
                hasFilter && statusNames.contains(OrderStatus.PENDING.name()),
                hasFilter && statusNames.contains(OrderStatus.SHIPPED.name()),
                pattern);
    }

    /**
     * 批量组装 OrderDto：本批全部订单明细一次（导出大批量时按 1000 单分片）批量取出分组，无逐单 N+1；
     * 每单明细顺序与单笔查询一致（仓储按 order id、明细 id 升序）。
     */
    private List<OrderDto> toDtos(List<OrderEntity> orders) {
        if (orders.isEmpty()) {
            return List.of();
        }
        Map<String, List<OrderItemEntity>> itemsByOrder = new LinkedHashMap<>();
        List<String> orderIds = orders.stream().map(OrderEntity::getId).toList();
        for (int from = 0; from < orderIds.size(); from += 1000) {
            List<String> chunk = orderIds.subList(from, Math.min(orderIds.size(), from + 1000));
            for (OrderItemEntity item : orderItemRepository.findByOrderIdsWithBook(chunk)) {
                itemsByOrder.computeIfAbsent(item.getOrder().getId(), k -> new ArrayList<>()).add(item);
            }
        }
        return orders.stream()
                .map(order -> toDto(order, itemsByOrder.getOrDefault(order.getId(), List.of())))
                .toList();
    }

    /** 后台发货：仅 PENDING → SHIPPED（写 shipped_at、state=true）；已 SHIPPED 幂等不改时间；其余 409。 */
    @Transactional
    public OrderDto confirmOrder(String orderId) {
        return doConfirmOrder(orderId).order();
    }

    /**
     * 后台订单批量确认发货：复用单笔 doConfirmOrder 语义（PENDING→SHIPPED、已 SHIPPED 幂等、其余 409、不存在 404）。
     * 部分成功事务边界（为什么一单失败绝不回滚其他已成功单）：
     * 1) 本方法刻意不加 @Transactional，调用方 AdminController 也无事务，因此外层不存在共享大事务；
     * 2) 不直接 this.confirmOrder(id)——同类自调用绕过 Spring 事务代理，@Transactional 不会生效，且 @Modifying
     *    在无事务环境下执行会抛 TransactionRequiredException；
     * 3) 改为对每笔订单调用 batchConfirmTxTemplate（PROPAGATION_REQUIRES_NEW）开启独立物理事务，execute 正常返回时
     *    该笔已提交；任何 BusinessException / 数据异常只回滚当前这一笔的小事务并在下一笔开始前结束，绝不会把其他已提交订单改回去；
     * 4) SHIPPED 与 ALREADY_SHIPPED 由内部方法显式返回 shippedNow 标记区分（依据 shipIfPending 是否命中 1 行），不靠猜；
     *    通知只在 shippedNow=true 分支内由 doConfirmOrder 发送，与单笔口径完全一致。
     * 请求级校验失败（null/空列表、超过 100 笔）抛 BusinessException(400) 整批拒绝；单笔失败只记入 results。
     */
    public OrderConfirmBatchDto confirmOrdersBatch(ConfirmBatchRequest request) {
        List<String> rawIds = request == null ? null : request.orderIds();
        if (rawIds == null || rawIds.isEmpty()) {
            throw BusinessException.badRequest("请至少选择一笔订单");
        }
        if (rawIds.size() > MAX_BATCH_CONFIRM_SIZE) {
            throw BusinessException.badRequest("一次最多批量发货 " + MAX_BATCH_CONFIRM_SIZE + " 笔");
        }

        List<OrderConfirmBatchDto.Item> results = new ArrayList<>();
        Set<String> seenIds = new LinkedHashSet<>();
        int shippedCount = 0;
        int alreadyShippedCount = 0;
        int failedCount = 0;

        for (String rawId : rawIds) {
            if (rawId == null || rawId.isBlank()) {
                // null/空白元素不对集合注解拦截，逐条计入失败报告
                failedCount++;
                results.add(new OrderConfirmBatchDto.Item(rawId, "FAILED", "订单号不能为空或纯空白，无法确认发货"));
                continue;
            }
            String orderId = rawId.trim();
            if (!seenIds.add(orderId)) {
                continue; // 重复 id 去重，只处理并在报告里出现一次
            }
            try {
                ConfirmResult outcome = batchConfirmTxTemplate == null
                        ? doConfirmOrder(orderId)
                        : batchConfirmTxTemplate.execute(status -> doConfirmOrder(orderId));
                if (outcome != null && outcome.shippedNow()) {
                    shippedCount++;
                    results.add(new OrderConfirmBatchDto.Item(orderId, "SHIPPED", "已确认发货"));
                } else {
                    alreadyShippedCount++;
                    results.add(new OrderConfirmBatchDto.Item(orderId, "ALREADY_SHIPPED", "此前已发货，未重复处理"));
                }
            } catch (BusinessException e) {
                failedCount++;
                results.add(new OrderConfirmBatchDto.Item(orderId, "FAILED",
                        e.getMessage() == null || e.getMessage().isBlank() ? "该订单当前状态不允许发货" : e.getMessage()));
            } catch (Exception e) {
                // 单笔非预期异常（如并发数据库异常）同样只记该笔失败，不中断后续订单
                log.warn("批量确认发货单笔异常（已隔离，不影响其余订单）：orderId={}, error={}", orderId, e.toString());
                failedCount++;
                results.add(new OrderConfirmBatchDto.Item(orderId, "FAILED", "发货处理失败，请稍后重试"));
            }
        }

        return new OrderConfirmBatchDto(results.size(), shippedCount, alreadyShippedCount, failedCount, results);
    }

    private static final int MAX_BATCH_CONFIRM_SIZE = 100;

    /** 单笔发货结果：shippedNow=true 表示本次真正命中 shipIfPending 完成 PENDING→SHIPPED；false 表示此前/并发已发货幂等。 */
    private record ConfirmResult(OrderDto order, boolean shippedNow) {}

    /** 单笔发货核心逻辑（须在事务内调用）：与单笔 confirmOrder 的校验、条件 UPDATE、重读与通知时机完全一致。 */
    private ConfirmResult doConfirmOrder(String orderId) {
        OrderEntity order = orderRepository.findById(orderId)
                .orElseThrow(() -> BusinessException.notFound("订单不存在"));
        OrderStatus current = order.resolvedStatus();
        if (current == OrderStatus.SHIPPED) {
            return new ConfirmResult(toDto(order, orderItemRepository.findByOrderIdOrderById(orderId)), false);
        }
        if (current != OrderStatus.PENDING) {
            throw BusinessException.conflict(shipConflictMessage(current));
        }
        int updated = orderRepository.shipIfPending(orderId, LocalDateTime.now(clock));
        if (updated == 0) {
            OrderEntity fresh = orderRepository.findById(orderId)
                    .orElseThrow(() -> BusinessException.notFound("订单不存在"));
            OrderStatus latest = fresh.resolvedStatus();
            if (latest == OrderStatus.SHIPPED) {
                return new ConfirmResult(toDto(fresh, orderItemRepository.findByOrderIdOrderById(orderId)), false);
            }
            throw BusinessException.conflict(shipConflictMessage(latest));
        }
        OrderEntity fresh = orderRepository.findById(orderId)
                .orElseThrow(() -> BusinessException.notFound("订单不存在"));
        // 仅 shipIfPending 命中 1 行（真正 PENDING→SHIPPED）才通知；上面已 SHIPPED 幂等返回不发
        notifyOrderEvent(fresh.getUserId(), NotificationType.ORDER_SHIPPED, orderId);
        return new ConfirmResult(toDto(fresh, orderItemRepository.findByOrderIdOrderById(orderId)), true);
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

        int updated = orderRepository.cancelIfPending(orderId, LocalDateTime.now(clock));
        if (updated == 0) {
            OrderEntity fresh = orderRepository.findById(orderId)
                    .orElseThrow(() -> BusinessException.notFound(OWNERSHIP_MESSAGE));
            if (fresh.resolvedStatus() == OrderStatus.CANCELLED) {
                return toDto(fresh, orderItemRepository.findByOrderIdOrderById(orderId));
            }
            throw BusinessException.conflict(cancelConflictMessage(fresh.resolvedStatus()));
        }

        List<OrderItemEntity> items = orderItemRepository.findByOrderIdOrderById(orderId);
        // 秒杀单：活动进行中库存与限购额度归还活动池（请求置 CANCELLED），此时绝不再回补
        // book.stock，避免同一件库存双份；活动已结束/已停用或旧数据则回退下面的图书库存回补。
        boolean returnedToSeckillPool = seckillOrderCancelService != null
                && "SECKILL".equals(order.getSource())
                && seckillOrderCancelService.restoreAfterOrderCancel(order, LocalDateTime.now(clock));
        if (!returnedToSeckillPool) {
            // 按图书聚合回补数量（同单同书多行只回补/触发一次），并在回补前记录旧库存，
            // 供回补后判定「缺货→有货」触发到货提醒；旧库存取回补前实查值，不用明细关联实体。
            Map<String, Integer> restoreQtyByBookId = new LinkedHashMap<>();
            Map<String, BookEntity> bookById = new LinkedHashMap<>();
            for (OrderItemEntity item : items) {
                Integer qty = item.getQuantity();
                if (item.getBook() != null && qty != null && qty > 0) {
                    restoreQtyByBookId.merge(item.getBook().getId(), qty, Integer::sum);
                    bookById.putIfAbsent(item.getBook().getId(), item.getBook());
                }
            }
            Map<String, Integer> oldStockByBookId = new LinkedHashMap<>();
            for (String bookId : restoreQtyByBookId.keySet()) {
                bookRepository.findById(bookId)
                        .ifPresent(book -> oldStockByBookId.put(bookId, book.getStock()));
            }
            for (Map.Entry<String, Integer> entry : restoreQtyByBookId.entrySet()) {
                // stock=null 或图书行不存在时 UPDATE 命中 0 行不动；同事务内要么全回补要么整体回滚。
                int restored = bookRepository.restoreStock(entry.getKey(), entry.getValue());
                if (restored > 0) {
                    notifyStockArrivedAfterCancelRestore(bookById.get(entry.getKey()),
                            oldStockByBookId.get(entry.getKey()), entry.getValue());
                }
            }
        }
        OrderEntity fresh = orderRepository.findById(orderId)
                .orElseThrow(() -> BusinessException.notFound(OWNERSHIP_MESSAGE));
        // 使用了优惠券的订单取消：同事务把仍绑定本单的券回退为可用（已过期则置 EXPIRED），
        // 条件更新保证重复取消/并发取消不会多次回退。
        if (fresh.getCouponId() != null && couponService != null) {
            couponService.restoreForCancelledOrder(fresh.getCouponId(), fresh.getId());
        }
        // 仅 cancelIfPending 命中 1 行（真正 PENDING→CANCELLED）且库存回补完成才通知；重复取消在上面已幂等返回
        notifyOrderEvent(fresh.getUserId(), NotificationType.ORDER_CANCELLED, orderId);
        return toDto(fresh, items);
    }

    /**
     * 取消订单回补库存后的到货提醒触发：仅旧库存非 null 且 <=0、回补后 >0 才通知订阅者
     * （本来有货 / 库存未知不触发，与后台编辑/补货同一口径）。restoreStock 不清一级缓存，
     * 回补后重查会拿到旧库存实体，故用「旧库存+回补数量」组装图书快照传给触发方法，
     * 触发方法只用 id/书名/库存判定。任何异常只 warn，绝不回滚取消订单事务。
     */
    private void notifyStockArrivedAfterCancelRestore(BookEntity book, Integer oldStock, int restoredQty) {
        if (stockAlertSubscriptionService == null || book == null || oldStock == null || oldStock > 0) {
            return;
        }
        try {
            BookEntity snapshot = new BookEntity();
            snapshot.setId(book.getId());
            snapshot.setName(book.getName());
            snapshot.setStock(oldStock + restoredQty);
            stockAlertSubscriptionService.notifyStockArrivedOnRestock(snapshot, oldStock);
        } catch (Exception e) {
            log.warn("取消订单回补到货提醒触发异常（不影响订单取消）：bookId={}, error={}",
                    book.getId(), e.toString());
        }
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
        int updated = orderRepository.completeIfShipped(orderId, LocalDateTime.now(clock));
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

    /**
     * 订单一键复购（再次购买）：把本人订单的商品合并进当前 X-Cart-Token 购物车。
     * 口径（与 README「订单一键复购契约」一致）：
     * 1) 归属：订单不存在 404「订单不存在」；不是本人订单一律 403「只能复购自己的订单」——与 getOrderForUser 的
     *    404（不存在）/403（他人）状态码口径一致，但刻意不启用 getOrderForUser 的 admin 放行：管理员能看他人详情，
     *    也绝不能复购他人订单；userId 只取登录态，控制器不接收请求体，前端传价格/数量/userId 均无效。
     * 2) 空订单（无任何订单商品行）：400「这笔订单没有可再次购买的商品」，不返回空成功、不生成新 token、不动购物车。
     * 3) 合并方式：同一本书在订单里出现多行先按 bookId 合并请求数量再处理（与逐行累加结果等价，且明细一书一条更清晰）。
     * 4) 逐书规则：图书已删除/不存在 → 跳过（orderitem 无书名快照列，书已删时 bookName 回退「该图书」）；stock=0 → 跳过记缺货；
     *    stock>0 → 实际加入 min(请求数量, stock - 购物车已有数量)，且单书总量不超过 99；stock=NULL → 按请求数量加入但受 99 上限封顶。
     * 5) 非幂等：重复点击「再次购买」每次都按上述规则再累加一遍（直到库存/99 封顶），不做幂等去重、不静默吞掉；复购只加购物车，不扣库存、不建订单。
     * 6) 事务与部分跳过：本方法 @Transactional，写购物车复用 cartService.addManyCapped 同事务提交；单条缺货/删书/封顶只记入明细，
     *    不回滚其它已加入的书。全部跳过时仍返回 200（added 为空、skipped 明细、未变的购物车）。
     * 7) skippedCount 口径：未全量加入的合并商品条数 = skipped.size()（加入 0 本）+ added 中 addedQuantity < requestedQuantity 的部分封顶条数；
     *    added 只放实际加入数量 > 0 的明细（含部分封顶），故 added 与 skipped 列表互不重叠。
     */
    @Transactional
    public BuyAgainDto buyAgain(String orderId, String userId, String cartToken) {
        OrderEntity order = orderRepository.findById(orderId)
                .orElseThrow(() -> BusinessException.notFound("订单不存在"));
        if (userId == null || !userId.equals(order.getUserId())) {
            throw BusinessException.forbidden("只能复购自己的订单");
        }

        List<Object[]> rows = orderItemRepository.findBuyAgainLines(orderId);
        if (rows.isEmpty()) {
            throw BusinessException.badRequest("这笔订单没有可再次购买的商品");
        }

        // 同一本书多行先合并请求数量；bookId 为空的异常行单独收集按已删书跳过报告
        Map<String, Integer> requestedByBook = new LinkedHashMap<>();
        List<Integer> nullBookQuantities = new ArrayList<>();
        for (Object[] row : rows) {
            int qty = row[0] instanceof Number n ? Math.max(0, n.intValue()) : 0;
            Object rawBookId = row.length > 1 ? row[1] : null;
            String bookId = rawBookId == null ? null : rawBookId.toString();
            if (bookId == null || bookId.isBlank()) {
                nullBookQuantities.add(qty);
            } else {
                requestedByBook.merge(bookId, qty, (a, b) -> (int) Math.min(Integer.MAX_VALUE, (long) a + (long) b));
            }
        }

        Map<String, Integer> currentCart = cartService.snapshot(cartToken);
        List<BuyAgainItemDto> added = new ArrayList<>();
        List<BuyAgainItemDto> skipped = new ArrayList<>();
        Map<String, Integer> increments = new LinkedHashMap<>();
        int partialCount = 0;

        for (Map.Entry<String, Integer> entry : requestedByBook.entrySet()) {
            String bookId = entry.getKey();
            int requested = entry.getValue();
            BookEntity book = bookRepository.findById(bookId).orElse(null);
            if (book == null) {
                skipped.add(new BuyAgainItemDto(bookId, "该图书", requested, 0,
                        "该图书已下架或被删除，已跳过"));
                continue;
            }
            boolean hasName = book.getName() != null && !book.getName().isBlank();
            String bookName = hasName ? book.getName() : "该图书";
            String label = hasName ? "《" + bookName + "》" : bookName;
            Integer stock = book.getStock();
            if (stock != null && stock <= 0) {
                skipped.add(new BuyAgainItemDto(bookId, bookName, requested, 0,
                        label + "暂时缺货，已跳过"));
                continue;
            }

            int current = currentCart.getOrDefault(bookId, 0);
            int maxAllowed = stock != null
                    ? Math.min(CartService.MAX_QUANTITY_PER_BOOK, stock)
                    : CartService.MAX_QUANTITY_PER_BOOK;
            int room = Math.max(0, maxAllowed - current);
            int actual = Math.min(requested, room);
            boolean stockLimited = stock != null && stock <= CartService.MAX_QUANTITY_PER_BOOK;

            if (actual <= 0) {
                String reason = stockLimited
                        ? label + "库存只有 " + stock + " 本，购物车中已有 " + current + " 本，未再加入"
                        : label + "购物车单书已达 " + CartService.MAX_QUANTITY_PER_BOOK
                                + " 本上限（当前已有 " + current + " 本），未再加入";
                skipped.add(new BuyAgainItemDto(bookId, bookName, requested, 0, reason));
            } else if (actual < requested) {
                String reason = stockLimited
                        ? label + "库存只有 " + stock + " 本，已按库存上限加入 " + actual + " 本"
                        : label + "购物车单书最多 " + CartService.MAX_QUANTITY_PER_BOOK
                                + " 本，已按上限加入 " + actual + " 本";
                added.add(new BuyAgainItemDto(bookId, bookName, requested, actual, reason));
                increments.put(bookId, actual);
                partialCount++;
            } else {
                added.add(new BuyAgainItemDto(bookId, bookName, requested, actual, "已加入"));
                increments.put(bookId, actual);
            }
        }

        for (Integer qty : nullBookQuantities) {
            skipped.add(new BuyAgainItemDto(null, "该图书", qty, 0, "该图书已下架或被删除，已跳过"));
        }

        CartDto cart = cartService.addManyCapped(cartToken, increments);
        int addedTotalQuantity = added.stream().mapToInt(BuyAgainItemDto::addedQuantity).sum();
        int skippedCount = skipped.size() + partialCount;
        return new BuyAgainDto(cart, List.copyOf(added), List.copyOf(skipped), addedTotalQuantity, skippedCount);
    }

    /**
     * 秒杀异步落单（供 MQ 消费者在事务内调用）：不读购物车、不再扣 book.stock
     * （活动创建时已一次性预扣活动库存，活动库存由 SeckillOrderProcessor 同事务扣减），
     * 按秒杀单价生成一条正常订单与明细。seckillRequestId 唯一，MQ 重复投递时返回首单。
     */
    @Transactional
    public OrderDto createSeckillOrder(String userId, String seckillRequestId,
                                       String bookId, int quantity, double unitPrice) {
        Optional<OrderEntity> existing = orderRepository.findBySeckillRequestId(seckillRequestId);
        if (existing.isPresent()) {
            return toDto(existing.get(), orderItemRepository.findByOrderIdOrderById(existing.get().getId()));
        }
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> BusinessException.unauthorized("秒杀用户不存在，无法下单"));
        BookEntity book = bookRepository.findById(bookId)
                .orElseThrow(() -> BusinessException.badRequest("秒杀图书已下架"));
        if (quantity <= 0 || unitPrice < 0) {
            throw BusinessException.badRequest("秒杀数量或价格不正确");
        }
        double subtotal = Money.subtotal(unitPrice, quantity);
        OrderEntity order = new OrderEntity();
        order.setId(UUID.randomUUID().toString());
        order.setOrdertime(LocalDateTime.now(clock));
        order.applyStatus(OrderStatus.PENDING);
        order.setUser(user);
        order.setPrice(subtotal);
        order.setSource("SECKILL");
        order.setSeckillRequestId(seckillRequestId);
        order.setDiscountAmount(0.0);
        orderRepository.save(order);

        OrderItemEntity item = new OrderItemEntity();
        item.setId(UUID.randomUUID().toString());
        item.setQuantity(quantity);
        item.setPrice(subtotal);
        item.setBook(book);
        item.setOrder(order);
        orderItemRepository.saveAll(List.of(item));
        return toDto(order, List.of(item));
    }

    /** 秒杀落单事务提交后由消费者调用，发送 ORDER_CREATED 站内通知（失败只 warn，不影响落单）。 */
    public void notifyOrderCreatedAfterCommit(String userId, String orderId) {
        notifyOrderEvent(userId, NotificationType.ORDER_CREATED, orderId);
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
                order.getShippedAt(), order.getCompletedAt(), order.getCancelledAt(),
                order.getBuyerRemark(), order.getDiscountAmount(), order.getCouponId(),
                order.getCouponName(), order.getSource(), order.getSeckillRequestId());
    }
}
