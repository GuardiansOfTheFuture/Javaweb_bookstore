package com.bookstore.service;

import com.bookstore.domain.FaqEntity;
import com.bookstore.dto.KbSearchResponse.FaqHit;
import com.bookstore.repository.FaqRepository;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * FAQ retrieval reads live rows from the faq table (enabled=true only), in sort_order.
 * No FAQ text is hardcoded in Java anymore; admin edits take effect immediately on the
 * next KB/AI query. Shipping/return answers in the demo seed deliberately refuse to
 * invent fixed standards, and stock is always read live from book.stock.
 */
@Component
public class KnowledgeBase {
    public record FaqEntry(String question, String answer, List<String> keywords) {}

    private final FaqRepository faqRepository;

    public KnowledgeBase(FaqRepository faqRepository) {
        this.faqRepository = faqRepository;
    }

    public List<FaqEntry> allFaqs() {
        return faqRepository.findByEnabledTrueOrderBySortOrderAscCreatedAtAscIdAsc().stream()
                .map(KnowledgeBase::toEntry).toList();
    }

    /** Same ranking rules as legacy KnowledgeBase.searchFaqs. */
    public List<FaqHit> searchFaqs(List<String> terms, int limit) {
        return allFaqs().stream()
                .map(entry -> {
                    int score = 0;
                    for (String term : terms) {
                        if (term.isEmpty()) {
                            continue;
                        }
                        for (String keyword : entry.keywords()) {
                            if (keyword.contains(term) || term.contains(keyword)) {
                                score += 3;
                                break;
                            }
                        }
                        if (entry.question().contains(term)) {
                            score += 2;
                        } else if (entry.answer().contains(term)) {
                            score += 1;
                        }
                    }
                    return score > 0 ? new FaqHit(entry.question(), entry.answer(), score) : null;
                })
                .filter(hit -> hit != null)
                .sorted(Comparator.comparingInt(FaqHit::score).reversed())
                .limit(limit)
                .toList();
    }

    /** Convenience for tests and diagnostics. */
    public long size() {
        return allFaqs().size();
    }

    private static FaqEntry toEntry(FaqEntity entity) {
        List<String> keywords = entity.getKeywords() == null || entity.getKeywords().isBlank()
                ? List.of()
                : Arrays.stream(entity.getKeywords().split("[,，]"))
                        .map(String::trim).filter(s -> !s.isEmpty()).toList();
        return new FaqEntry(entity.getQuestion(), entity.getAnswer(), keywords);
    }
}
