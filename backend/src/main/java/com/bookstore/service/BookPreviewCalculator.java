package com.bookstore.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 公开试读 10% 字数口径纯计算（唯一实现，公开接口与知识库检索共用，杜绝口径漂移与泄露）。
 *
 * <p>口径（代码与 README 同步声明）：
 * <ul>
 *   <li>字数按 Java 字符数计算（content.length()，含标点换行，不折行不换算词数），章节先按 chapterNo 升序排列。</li>
 *   <li>totalChars = 该书全部试读章节完整正文 charCount 之和。</li>
 *   <li>previewLimitChars = floor(totalChars × 10%) = totalChars / 10（向下取整，保证严格不超过总字数 10%）。</li>
 *   <li>按章序依次消耗额度：完整落在额度内的章节原样返回（readable=true, truncated=false）；
 *       跨越额度的那一章正文严格截断到剩余额度（substring(0, 剩余额度)，readable=true, truncated=true）；
 *       额度耗尽后的章节仅保留目录标题，content 恒为空串 ""（readable=false, truncated=false，对应「购买后解锁」）。</li>
 *   <li>章节 charCount 字段始终是该章完整正文的字符数（篇幅元数据，不是返回正文本体）；
 *       调用方绝不可用 content 之外的字段拼接正文。</li>
 *   <li>无任何试读章节行、或正文总长过小导致 10% 额度为 0 时：hasPreview=false 且 chapters=[]，如实空状态不编造。</li>
 * </ul>
 */
public final class BookPreviewCalculator {
    public static final int PREVIEW_PERCENT = 10;

    private BookPreviewCalculator() {}

    public record SourceChapter(int chapterNo, String title, String content) {}

    public record ComputedChapter(int chapterNo, String title, String content,
                                  int charCount, boolean readable, boolean truncated) {}

    public record Result(int totalChapters, long totalChars, long previewLimitChars,
                         boolean hasPreview, List<ComputedChapter> chapters) {}

    public static Result compute(List<SourceChapter> source) {
        if (source == null || source.isEmpty()) {
            return new Result(0, 0L, 0L, false, List.of());
        }
        List<SourceChapter> ordered = new ArrayList<>(source);
        ordered.sort(Comparator.comparingInt(SourceChapter::chapterNo));

        long totalChars = 0L;
        for (SourceChapter ch : ordered) {
            String full = ch.content() == null ? "" : ch.content();
            totalChars += full.length();
        }
        long limit = totalChars / 10L;
        if (limit <= 0L) {
            return new Result(ordered.size(), totalChars, 0L, false, List.of());
        }

        long remaining = limit;
        List<ComputedChapter> items = new ArrayList<>(ordered.size());
        for (SourceChapter ch : ordered) {
            String full = ch.content() == null ? "" : ch.content();
            String safeTitle = ch.title() == null ? "" : ch.title();
            if (remaining > 0L && !full.isEmpty()) {
                int take = (int) Math.min((long) full.length(), remaining);
                String visible = full.substring(0, take);
                boolean truncated = take < full.length();
                remaining -= take;
                items.add(new ComputedChapter(ch.chapterNo(), safeTitle, visible,
                        full.length(), !visible.isEmpty(), truncated));
            } else {
                items.add(new ComputedChapter(ch.chapterNo(), safeTitle, "",
                        full.length(), false, false));
            }
        }
        return new Result(ordered.size(), totalChars, limit, true, List.copyOf(items));
    }
}
