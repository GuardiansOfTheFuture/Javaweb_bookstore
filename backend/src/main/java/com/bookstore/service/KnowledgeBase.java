package com.bookstore.service;

import com.bookstore.dto.KbSearchResponse.FaqHit;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

/**
 * The 7 store FAQs, ported verbatim from legacy ai.KnowledgeBase.
 * Book facts are never duplicated here: they are read live from the book table.
 * Answers deliberately refuse to invent shipping fees or return windows;
 * stock is reported strictly from book.stock (null means unknown, never invented).
 */
@Component
public class KnowledgeBase {
    public record FaqEntry(String question, String answer, List<String> keywords) {}

    private static final List<FaqEntry> FAQ = List.of(
            new FaqEntry(
                    "怎么买书？下单流程是什么？",
                    "先注册并登录账号，在首页或分类里找到想买的书，加入购物车后到购物车页面确认数量，再提交订单即可。提交后可以在「我的订单」里查看订单状态。",
                    List.of("买书", "下单", "购买", "购物车", "流程", "怎么买")),
            new FaqEntry(
                    "运费怎么算？多久发货？",
                    "运费和发货时效以提交订单时页面显示为准，本店暂未在知识库里维护固定运费标准；如果页面没有显示，请先不要付款，联系店主确认。",
                    List.of("运费", "邮费", "发货", "快递", "配送", "多久")),
            new FaqEntry(
                    "可以退货或换货吗？",
                    "退换货规则以订单页面和店主确认为准，本店暂未在知识库里维护固定的退换期限。收到书后如有破损或错发，请保留订单信息联系店主处理。",
                    List.of("退货", "换货", "退款", "破损", "错发")),
            new FaqEntry(
                    "怎么注册和登录？忘记密码怎么办？",
                    "点击首页的注册入口填写用户名、密码和联系方式即可注册，注册后用用户名和密码登录。当前版本还没有自助找回密码功能，忘记密码请联系店主重置。",
                    List.of("注册", "登录", "账号", "密码", "忘记")),
            new FaqEntry(
                    "怎么查看我的订单？",
                    "登录后进入「我的订单」即可查看自己提交过的订单和明细；未登录时看不到订单，请先登录再查看。",
                    List.of("订单", "我的订单", "查看订单", "订单状态")),
            new FaqEntry(
                    "书的价格和库存准确吗？",
                    "价格以书目页面和提交订单时显示的为准。库存以书目页、购物车和知识库检索结果中显示的为准："
                            + "「库存 N」表示当前在售 N 本，「缺货」表示暂时无货，「库存未知」表示尚未维护库存数据；"
                            + "未维护库存的书如需要确认，下单前可联系店主。",
                    List.of("价格", "库存", "有货", "缺货", "多少钱")),
            new FaqEntry(
                    "能推荐几本书吗？",
                    "可以告诉 AI 助手你喜欢的作者、题材或书名关键词，它会先在本店书目里检索再推荐；只会推荐书目里真实存在的书，不会编造书名和价格。",
                    List.of("推荐", "荐书", "好看", "书单"))
    );

    public List<FaqEntry> allFaqs() {
        return FAQ;
    }

    /** Same ranking rules as legacy KnowledgeBase.searchFaqs. */
    public List<FaqHit> searchFaqs(List<String> terms, int limit) {
        return FAQ.stream()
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
        return FAQ.size();
    }
}
