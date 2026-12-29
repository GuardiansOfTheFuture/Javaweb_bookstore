package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bookstore.service.BookPreviewCalculator;
import com.bookstore.service.BookPreviewCalculator.ComputedChapter;
import com.bookstore.service.BookPreviewCalculator.Result;
import com.bookstore.service.BookPreviewCalculator.SourceChapter;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Pure unit checks for the strict 10% character-cap rule (no Spring context). */
class BookPreviewCalculatorTest {

    @Test
    void truncatesCrossBoundaryChapterAndLocksRemainingWithoutAnyLeak() {
        String c1 = "甲".repeat(40);
        String c2 = "乙".repeat(300);
        String c3 = "丙".repeat(300) + "绝不外泄暗号";
        // totalChars = 646 -> limit = floor(64.6) = 64；第 1 章完整可读 40 字，第 2 章截断到 24 字，第 3 章锁定 content=""。
        Result r = BookPreviewCalculator.compute(List.of(
                new SourceChapter(1, "第1章", c1),
                new SourceChapter(2, "第2章", c2),
                new SourceChapter(3, "第3章", c3)));

        assertTrue(r.hasPreview());
        assertEquals(3, r.totalChapters());
        assertEquals(646L, r.totalChars());
        assertEquals(64L, r.previewLimitChars());
        assertEquals(10, BookPreviewCalculator.PREVIEW_PERCENT);

        ComputedChapter ch1 = r.chapters().get(0);
        assertEquals(40, ch1.charCount());
        assertTrue(ch1.readable());
        assertFalse(ch1.truncated());
        assertEquals(c1, ch1.content());

        ComputedChapter ch2 = r.chapters().get(1);
        assertEquals(300, ch2.charCount(), "charCount 是整章篇幅元数据");
        assertEquals(24, ch2.content().length());
        assertTrue(ch2.readable());
        assertTrue(ch2.truncated());
        assertEquals(c2.substring(0, 24), ch2.content());
        assertFalse(ch2.content().contains("乙".repeat(25)), "跨界章第 25 个字及之后绝不返回");

        ComputedChapter ch3 = r.chapters().get(2);
        assertTrue(ch3.title().length() > 0, "目录保留全部章标题");
        assertEquals("", ch3.content());
        assertFalse(ch3.readable());
        assertFalse(ch3.truncated());

        long returnedChars = r.chapters().stream().mapToLong(c -> c.content().length()).sum();
        assertEquals(64L, returnedChars, "累计返回正文不超过 10% 上限");
    }

    @Test
    void floorDivisionNeverExceedsTenPercentAndZeroLimitYieldsEmptyPreview() {
        Result tiny = BookPreviewCalculator.compute(List.of(new SourceChapter(1, "短章", "1".repeat(90))));
        assertEquals(9L, tiny.previewLimitChars());
        assertTrue(tiny.hasPreview());
        assertEquals(9, tiny.chapters().get(0).content().length());
        assertEquals(90L, tiny.totalChars());

        // 总字数 9 -> floor(0.9) = 0，如实返回 hasPreview=false 与空目录，不强行多送第 1 章突破 10%。
        Result zeroLimit = BookPreviewCalculator.compute(List.of(new SourceChapter(1, "极短", "123456789")));
        assertFalse(zeroLimit.hasPreview());
        assertEquals(0L, zeroLimit.previewLimitChars());
        assertTrue(zeroLimit.chapters().isEmpty());
        assertEquals(9L, zeroLimit.totalChars());
    }

    @Test
    void emptySourceAndUnsortedChapterNumbersAreHandledDeterministically() {
        Result empty = BookPreviewCalculator.compute(List.of());
        assertFalse(empty.hasPreview());
        assertEquals(0, empty.totalChapters());
        assertEquals(0L, empty.totalChars());
        assertEquals(0L, empty.previewLimitChars());
        assertTrue(empty.chapters().isEmpty());

        Result shuffled = BookPreviewCalculator.compute(List.of(
                new SourceChapter(3, "第3章", "C".repeat(100)),
                new SourceChapter(1, "第1章", "A".repeat(100)),
                new SourceChapter(2, "第2章", "B".repeat(100))));
        assertEquals(300L, shuffled.totalChars());
        assertEquals(30L, shuffled.previewLimitChars());
        assertEquals(1, shuffled.chapters().get(0).chapterNo());
        assertEquals("A".repeat(30), shuffled.chapters().get(0).content());
        assertEquals(2, shuffled.chapters().get(1).chapterNo());
        assertEquals("", shuffled.chapters().get(1).content());
        assertEquals(3, shuffled.chapters().get(2).chapterNo());
    }
}
