package com.bookstore.service;

import com.bookstore.common.BusinessException;
import com.bookstore.common.PageResponse;
import com.bookstore.domain.BookEntity;
import com.bookstore.domain.UserFavoriteEntity;
import com.bookstore.dto.BookDto;
import com.bookstore.dto.FavoriteDto;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.UserFavoriteRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 登录用户收藏/心愿单。目标用户由控制器从 AuthContext 传入（登录会话），服务不接受也不回传
 * 任何可选择其他用户的参数。收藏行落库 user_favorite，重启/多实例共享；图书信息每次实时查库，
 * 因此 stock 永远是真实值（null 未知 / 0 缺货 / >0 在售），不缓存、不编造。
 *
 * 与购物车失效行处理一致：后台删除图书后，读取列表时过滤掉软引用失效的收藏行并顺带清理残留，
 * 不 500、不返回幽灵书目。收藏与取消收藏均为幂等操作。
 * 收藏项内 BookDto 的 averageRating / reviewCount 与书目列表口径一致：本页一次
 * GROUP BY 批量汇总，不逐本查评价（无 N+1）。
 */
@Service
@Transactional
public class FavoriteService {
    private final UserFavoriteRepository favoriteRepository;
    private final BookRepository bookRepository;
    private final CatalogService catalogService;
    private final Clock clock;

    public FavoriteService(UserFavoriteRepository favoriteRepository, BookRepository bookRepository,
                           CatalogService catalogService, Clock clock) {
        this.favoriteRepository = favoriteRepository;
        this.bookRepository = bookRepository;
        this.catalogService = catalogService;
        this.clock = clock;
    }

    /**
     * 「我的收藏」服务端分页 + 关键词搜索（GET /api/favorites 新契约）：
     * - page/size 钳制与订单一致（page≥1、size 1~50），非数字在控制器绑定阶段 400 人话；
     * - q trim 后非空才生效：小写 + escapeLike 转义（!/%/_，与订单搜索同口径）拼 %pattern%，
     *   按书名/作者不区分大小写模糊匹配；空=不筛选；
     * - 筛选/排序（created_at desc, id desc）/分页全在数据库层（仓储 EXISTS JOIN 图书表），
     *   totalElements 为筛选后条数；本页图书一次批量取回 + toDtos 一条聚合查询，无 N+1；
     * - 读取前先清理失效行（图书已删除），失效行不进列表与 total，不返回幽灵书。
     */
    public PageResponse<FavoriteDto> listPage(String userId, int page, int size, String q) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(50, Math.max(1, size));
        favoriteRepository.deleteStaleByUserId(userId);
        String keyword = q == null ? "" : q.trim();
        String pattern = keyword.isEmpty() ? null
                : "%" + escapeLike(keyword.toLowerCase(Locale.ROOT)) + "%";
        Page<UserFavoriteEntity> result = favoriteRepository.findPageByUserId(userId,
                pattern != null, pattern, PageRequest.of(safePage - 1, safeSize));
        List<UserFavoriteEntity> rows = result.getContent();
        Map<String, BookEntity> booksById = bookRepository
                .findAllById(rows.stream().map(UserFavoriteEntity::getBookId).toList())
                .stream().collect(Collectors.toMap(BookEntity::getId, Function.identity()));
        List<BookEntity> books = new ArrayList<>(rows.size());
        List<LocalDateTime> favoritedAt = new ArrayList<>(rows.size());
        for (UserFavoriteEntity row : rows) {
            BookEntity book = booksById.get(row.getBookId());
            if (book == null) {
                // 理论上已被 EXISTS + 清理挡住；并发删书时跳过该行，不 500、不返回幽灵书。
                continue;
            }
            books.add(book);
            favoritedAt.add(row.getCreatedAt());
        }
        List<BookDto> dtos = catalogService.toDtos(books);
        List<FavoriteDto> items = new ArrayList<>(dtos.size());
        for (int i = 0; i < dtos.size(); i++) {
            items.add(new FavoriteDto(dtos.get(i), favoritedAt.get(i)));
        }
        return PageResponse.of(items, safePage, safeSize, result.getTotalElements());
    }

    /**
     * 本人全部已收藏 bookId（GET /api/favorites/ids 轻量接口）：供前端 store 判断全站
     * 收藏按钮状态，分页后第 2 页的书在首页也不会显示未收藏。只回 id 字符串数组，
     * 不含书目详情；失效行先清理且不返回。
     */
    public List<String> ids(String userId) {
        favoriteRepository.deleteStaleByUserId(userId);
        return favoriteRepository.findBookIdsByUserId(userId);
    }

    /** LIKE 通配符字面转义（转义符 '!'），与 OrderService.escapeLike 同一口径，防止 %/_/! 通配注入。 */
    private static String escapeLike(String value) {
        return value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    /**
     * 收藏一本书：幂等——重复收藏同一本不报错、不产生重复行，始终返回该收藏项
     * （契约见 README「收藏接口契约」）；bookId 不存在返回 404 人话提示。
     */
    public FavoriteDto add(String userId, String bookId) {
        BookEntity book = bookRepository.findById(bookId)
                .orElseThrow(() -> BusinessException.notFound("图书不存在或已下架，无法收藏"));
        UserFavoriteEntity row = favoriteRepository.findByUserIdAndBookId(userId, book.getId())
                .orElse(null);
        if (row == null) {
            row = new UserFavoriteEntity();
            row.setId(UUID.randomUUID().toString());
            row.setUserId(userId);
            row.setBookId(book.getId());
            // 截断到微秒：与 MySQL datetime(6)/H2 落库精度一致，幂等重复收藏返回同一 favoritedAt
            row.setCreatedAt(LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS));
            favoriteRepository.save(row);
        }
        return new FavoriteDto(catalogService.toDto(book), row.getCreatedAt());
    }

    /** 取消收藏：幂等——未收藏过也直接成功，不报错。 */
    public void remove(String userId, String bookId) {
        favoriteRepository.findByUserIdAndBookId(userId, bookId)
                .ifPresent(favoriteRepository::delete);
    }
}
