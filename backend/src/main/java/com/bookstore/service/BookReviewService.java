package com.bookstore.service;

import com.bookstore.common.BusinessException;
import com.bookstore.domain.BookReviewEntity;
import com.bookstore.dto.BookReviewDto;
import com.bookstore.dto.BookReviewSummaryDto;
import com.bookstore.dto.ReviewRequests.ReviewRequest;
import com.bookstore.repository.BookReviewRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 图书评价/评分。目标用户由控制器从 AuthContext（登录会话）传入 userId 与 username 快照，
 * 服务不接受任何可选择其他用户的参数，公开响应也不含 userId。
 *
 * 汇总口径：averageRating / reviewCount 全部按 book_review 真实行计算，无评价时
 * averageRating=null、reviewCount=0；图书被后台删除后软引用失效，公开接口先查书目再返回 404，
 * 残留评价行不阻塞删书（无外键）。
 */
@Service
@Transactional
public class BookReviewService {
    private final BookReviewRepository reviewRepository;
    private final CatalogService catalogService;

    public BookReviewService(BookReviewRepository reviewRepository, CatalogService catalogService) {
        this.reviewRepository = reviewRepository;
        this.catalogService = catalogService;
    }

    /** 公开评价列表 + 真实汇总；bookId 不存在返回 404 人话提示。 */
    public BookReviewSummaryDto list(String bookId) {
        catalogService.requireBook(bookId);
        List<BookReviewEntity> rows = reviewRepository.findByBookIdOrderByUpdatedAtDescIdDesc(bookId);
        List<BookReviewDto> reviews = rows.stream().map(BookReviewDto::from).toList();
        Double averageRating = null;
        if (!rows.isEmpty()) {
            long sum = rows.stream().mapToLong(BookReviewEntity::getRating).sum();
            averageRating = BigDecimal.valueOf(sum)
                    .divide(BigDecimal.valueOf(rows.size()), 1, RoundingMode.HALF_UP)
                    .doubleValue();
        }
        return new BookReviewSummaryDto(averageRating, reviews.size(), reviews);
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
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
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
        return BookReviewDto.from(row);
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
