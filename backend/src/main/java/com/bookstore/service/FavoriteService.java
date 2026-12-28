package com.bookstore.service;

import com.bookstore.common.BusinessException;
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
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 登录用户收藏/心愿单。目标用户由控制器从 AuthContext 传入（登录会话），服务不接受也不回传
 * 任何可选择其他用户的参数。收藏行落库 user_favorite，重启/多实例共享；图书信息每次实时查库，
 * 因此 stock 永远是真实值（null 未知 / 0 缺货 / >0 在售），不缓存、不编造。
 *
 * 与购物车失效行处理一致：后台删除图书后，读取列表时过滤掉软引用失效的收藏行并顺带清理残留，
 * 不 500、不返回幽灵书目。收藏与取消收藏均为幂等操作。
 * 收藏项内 BookDto 的 averageRating / reviewCount 与书目列表口径一致：整份列表一次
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

    /** 本人收藏列表，按收藏时间倒序；失效行被过滤并从库中清理。 */
    public List<FavoriteDto> list(String userId) {
        List<BookEntity> books = new ArrayList<>();
        List<LocalDateTime> favoritedAt = new ArrayList<>();
        for (UserFavoriteEntity row : favoriteRepository.findByUserIdOrderByCreatedAtDescIdDesc(userId)) {
            BookEntity book = bookRepository.findById(row.getBookId()).orElse(null);
            if (book == null) {
                favoriteRepository.delete(row);
                continue;
            }
            books.add(book);
            favoritedAt.add(row.getCreatedAt());
        }
        // 整份收藏列表只发一条聚合查询，保持与首页/分类/搜索卡片完全一致。
        List<BookDto> dtos = catalogService.toDtos(books);
        List<FavoriteDto> items = new ArrayList<>(dtos.size());
        for (int i = 0; i < dtos.size(); i++) {
            items.add(new FavoriteDto(dtos.get(i), favoritedAt.get(i)));
        }
        return items;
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
