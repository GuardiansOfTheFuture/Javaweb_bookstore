package com.bookstore.service;

import com.bookstore.common.BookRatings;
import com.bookstore.common.BusinessException;
import com.bookstore.common.PageResponse;
import com.bookstore.domain.BookEntity;
import com.bookstore.domain.BookReviewEntity;
import com.bookstore.dto.BookReviewDto;
import com.bookstore.dto.BookReviewSummaryDto;
import com.bookstore.dto.MyReviewDto;
import com.bookstore.dto.ReviewRequests.ReviewRequest;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.BookReviewRepository;
import com.bookstore.repository.OrderItemRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 图书评价/评分。目标用户由控制器从 AuthContext（登录会话）传入 userId 与 username 快照，
 * 服务不接受任何可选择其他用户的参数，公开响应也不含 userId。
 *
 * 汇总口径：averageRating / reviewCount / ratingDistribution 全部按 book_review 真实行全量计算
 * （数据库聚合，不受星级筛选与分页影响），无评价时 averageRating=null、reviewCount=0；
 * 图书被后台删除后软引用失效，公开接口查书目不存在返回 404，残留评价行不阻塞删书（无外键）。
 * 每条评价带 verifiedPurchase「已购评价」标识（作者有该书未取消订单，含 status=null 老行）；
 * 未购买不禁止发表，只是无此标。
 */
@Service
@Transactional
public class BookReviewService {
    private final BookReviewRepository reviewRepository;
    private final BookRepository bookRepository;
    private final OrderItemRepository orderItemRepository;
    private final CatalogService catalogService;
    private final Clock clock;

    public BookReviewService(BookReviewRepository reviewRepository, BookRepository bookRepository,
                             OrderItemRepository orderItemRepository,
                             CatalogService catalogService, Clock clock) {
        this.reviewRepository = reviewRepository;
        this.bookRepository = bookRepository;
        this.orderItemRepository = orderItemRepository;
        this.catalogService = catalogService;
        this.clock = clock;
    }

    /**
     * 公开评价分页 + 星级筛选 + 全量真实汇总（GET /api/books/{bookId}/reviews）：
     * - page/size 沿用图书/订单既有钳制（page≥1、size 1~50），超限钳制不报错；
     *   非数字在控制器绑定阶段由统一异常处理返回人话 400；
     * - rating 可选 1~5 整数（空=不筛选），0/6/小数/非数字等非法值 400 人话、不静默忽略；
     * - 筛选/排序（updated_at 倒序 + id 倒序）/分页全在数据库层，totalElements 为筛选后条数；
     * - averageRating / reviewCount / ratingDistribution 走全量聚合查询，不受筛选与分页影响，
     *   与列表/详情/收藏徽标共用 BookRatings 口径（一位小数 HALF_UP，无评价 averageRating=null）；
     * - currentUserId 为可选登录态（控制器手动解析 Bearer，无/无效 token 为 null 不 401）：
     *   登录且本人已评价时 mine 返回本人评价（不含 userId），否则 null；他人评价绝不串入 mine；
     * - bookId 不存在 404 人话（参数非法 400 先于 404，与 page/size 绑定失败口径一致）。
     */
    @Transactional(readOnly = true)
    public BookReviewSummaryDto list(String bookId, String currentUserId, int page, int size, String rating) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(50, Math.max(1, size));
        Integer ratingFilter = parseRatingFilter(rating);
        catalogService.requireBook(bookId);

        Page<BookReviewEntity> result = reviewRepository.findPageByBookId(bookId,
                ratingFilter != null, ratingFilter == null ? 0 : ratingFilter,
                PageRequest.of(safePage - 1, safeSize));
        // 「已购评价」判定：本页作者 + mine 作者去重后一次批量查（禁止逐条 N+1），
        // 口径见 OrderItemRepository.findVerifiedBuyerIds（已取消排除、老行计入）。
        BookReviewEntity mineRow = currentUserId == null ? null
                : reviewRepository.findByUserIdAndBookId(currentUserId, bookId).orElse(null);
        Set<String> authorIds = new HashSet<>();
        result.getContent().forEach(row -> authorIds.add(row.getUserId()));
        if (mineRow != null) {
            authorIds.add(mineRow.getUserId());
        }
        Set<String> verifiedBuyers = verifiedBuyerIds(bookId, authorIds);
        List<BookReviewDto> reviews = result.getContent().stream()
                .map(row -> BookReviewDto.from(row, verifiedBuyers.contains(row.getUserId())))
                .toList();

        Object[] aggregate = reviewRepository.aggregateByBookId(bookId).get(0);
        long reviewCount = ((Number) aggregate[0]).longValue();
        long ratingSum = aggregate[1] == null ? 0 : ((Number) aggregate[1]).longValue();
        Double averageRating = BookRatings.average(ratingSum, reviewCount);

        Map<String, Long> distribution = new LinkedHashMap<>();
        for (int star = 1; star <= 5; star++) {
            distribution.put(String.valueOf(star), 0L);
        }
        for (Object[] row : reviewRepository.distributionByBookId(bookId)) {
            distribution.put(String.valueOf(((Number) row[0]).intValue()),
                    ((Number) row[1]).longValue());
        }

        BookReviewDto mine = mineRow == null ? null
                : BookReviewDto.from(mineRow, verifiedBuyers.contains(mineRow.getUserId()));

        return new BookReviewSummaryDto(averageRating, (int) reviewCount, reviews,
                safePage, safeSize, result.getTotalElements(), result.getTotalPages(),
                mine, distribution);
    }


    /**
     * 「我的评价」服务端分页 + 关键词搜索（GET /api/profile/reviews，与收藏/到货提醒分页同一口径）：
     * - page/size 钳制一致（page≥1、size 1~50），非数字在控制器绑定阶段 400 人话；
     * - q trim 后非空才生效：小写 + escapeLike 转义（!/%/_，同口径）拼 %pattern%，
     *   按书名/作者/评价内容不区分大小写模糊匹配；空=不筛选；
     * - 筛选/排序（updated_at desc, id desc）/分页全在数据库层（仓储 EXISTS JOIN 图书表），
     *   totalElements 为筛选后条数；本页图书一次批量取回组装实时书名/作者/封面，无 N+1；
     * - 读取前先清理失效行（图书已删除），失效行不进列表与 total，不返回幽灵书；
     *   DTO 不含 userId，归属只由登录会话决定。
     */
    @Transactional
    public PageResponse<MyReviewDto> listMinePage(String userId, int page, int size, String q) {
        if (userId == null || userId.isBlank()) {
            throw BusinessException.unauthorized("请先登录后再操作");
        }
        int safePage = Math.max(1, page);
        int safeSize = Math.min(50, Math.max(1, size));
        reviewRepository.deleteStaleByUserId(userId);
        String keyword = q == null ? "" : q.trim();
        String pattern = keyword.isEmpty() ? null
                : "%" + escapeLike(keyword.toLowerCase(Locale.ROOT)) + "%";
        Page<BookReviewEntity> result = reviewRepository.findPageByUserId(userId,
                pattern != null, pattern, PageRequest.of(safePage - 1, safeSize));
        List<BookReviewEntity> rows = result.getContent();
        Map<String, BookEntity> booksById = bookRepository
                .findAllById(rows.stream().map(BookReviewEntity::getBookId).toList())
                .stream().collect(Collectors.toMap(BookEntity::getId, Function.identity()));
        List<MyReviewDto> items = new ArrayList<>(rows.size());
        for (BookReviewEntity row : rows) {
            BookEntity book = booksById.get(row.getBookId());
            if (book == null) {
                // 理论上已被 EXISTS + 清理挡住；并发删书时跳过该行，不 500、不返回幽灵书。
                continue;
            }
            items.add(MyReviewDto.of(row, book.getName(), book.getAuthor(), book.getImage()));
        }
        return PageResponse.of(items, safePage, safeSize, result.getTotalElements());
    }

    /** LIKE 通配符字面转义（转义符 '!'），与 FavoriteService.escapeLike 同一口径，防止 %/_/! 通配注入。 */
    private static String escapeLike(String value) {
        return value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    /** rating 筛选解析：空=不筛选；只接受 1~5 整数原文，小数/非数字/越界一律 400 人话。 */
    private Integer parseRatingFilter(String rating) {
        if (rating == null || rating.isBlank()) {
            return null;
        }
        String trimmed = rating.trim();
        int value;
        try {
            value = Integer.parseInt(trimmed);
        } catch (NumberFormatException e) {
            throw BusinessException.badRequest("星级筛选只能是 1 到 5 星，请重新选择");
        }
        if (value < 1 || value > 5) {
            throw BusinessException.badRequest("星级筛选只能是 1 到 5 星，请重新选择");
        }
        return value;
    }

    /**
     * 发表/修改本人评价：一人一书只有一行，已评价过只更新 rating / content / updated_at。
     * 返回该评价（不含 userId）；bookId 不存在 404，非法评分与空白内容 400 人话提示。
     */
    public BookReviewDto upsert(String userId, String username, String bookId, ReviewRequest request) {
        catalogService.requireBook(bookId);
        int rating = cleanRating(request == null ? null : request.rating());
        String content = cleanContent(request == null ? null : request.content());

        BookReviewEntity row = reviewRepository.findByUserIdAndBookId(userId, bookId).orElse(null);
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        if (row == null) {
            row = new BookReviewEntity();
            row.setId(UUID.randomUUID().toString());
            row.setUserId(userId);
            row.setUsername(username);
            row.setBookId(bookId);
            row.setCreatedAt(now);
        }
        // 一人一书一行：更新只覆盖 rating / content / updated_at，id 与展示名快照保持不变。
        row.setRating(rating);
        row.setContent(content);
        row.setUpdatedAt(now);
        reviewRepository.save(row);
        // 发表/修改后立刻带真实已购判定，作者能马上看到自己的「已购评价」标。
        return BookReviewDto.from(row, verifiedBuyerIds(bookId, Set.of(userId)).contains(userId));
    }

    /** 批量已购判定：作者集合为空短路不查库（IN 空集合在部分数据库报错）。 */
    private Set<String> verifiedBuyerIds(String bookId, Set<String> userIds) {
        if (userIds.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(orderItemRepository.findVerifiedBuyerIds(bookId, userIds));
    }

    /** 删除本人对该书的评价：幂等，没评价过也成功，绝不触碰他人行。 */
    public void deleteMine(String userId, String bookId) {
        reviewRepository.findByUserIdAndBookId(userId, bookId)
                .ifPresent(reviewRepository::delete);
    }

    private int cleanRating(Integer rating) {
        if (rating == null) {
            throw BusinessException.badRequest("请选择 1 到 5 星评分");
        }
        if (rating < 1 || rating > 5) {
            throw BusinessException.badRequest("评分只能是 1 到 5 星，请重新选择");
        }
        return rating;
    }

    /** content 去首尾空白后 1~1000 字；落库存去空白后的文本。 */
    private String cleanContent(String raw) {
        if (raw == null) {
            throw BusinessException.badRequest("请写下评价内容");
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            throw BusinessException.badRequest("请写下评价内容");
        }
        if (trimmed.length() > 1000) {
            throw BusinessException.badRequest("评价内容不能超过 1000 个字");
        }
        return trimmed;
    }
}
