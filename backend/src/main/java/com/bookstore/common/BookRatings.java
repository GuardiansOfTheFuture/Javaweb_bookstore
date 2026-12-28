package com.bookstore.common;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 评分汇总的唯一口径：算术平均保留一位小数（HALF_UP），无评价返回 null（不编造 0 分）。
 * 详情页评价区（BookReviewService）与列表/详情/收藏的批量汇总（CatalogService）共用此类，
 * 保证卡片徽标与评价区数字一致。
 */
public final class BookRatings {
    private BookRatings() {}

    /** 由真实总分与条数算平均分；count<=0 时为真实空状态 null。 */
    public static Double average(long sum, long count) {
        if (count <= 0) return null;
        return BigDecimal.valueOf(sum)
                .divide(BigDecimal.valueOf(count), 1, RoundingMode.HALF_UP)
                .doubleValue();
    }

    /** 数据库 AVG 已算好时，按同一口径保留一位小数。 */
    public static Double roundOneDecimal(double value) {
        return BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP).doubleValue();
    }
}
