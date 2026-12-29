package com.bookstore;

import com.bookstore.domain.FaqEntity;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Test-only mirror of the 8 demo FAQs in db/h2/data.sql and sql/demo-seed.sql:
 * 01..07 copied verbatim from the legacy KnowledgeBase, 08 added for book preview.
 * Explicitly demo data; never used by production code.
 */
final class DemoFaqSeed {
    private DemoFaqSeed() {}

    static List<FaqEntity> rows() {
        LocalDateTime t = LocalDateTime.of(2026, 12, 28, 0, 0);
        return List.of(
                row("demo-faq-01", "怎么买书？下单流程是什么？",
                        "先注册并登录账号，在首页或分类里找到想买的书，加入购物车后到购物车页面确认数量，再提交订单即可。提交后可以在「我的订单」里查看订单状态。",
                        "买书,下单,购买,购物车,流程,怎么买", 1, t),
                row("demo-faq-02", "运费怎么算？多久发货？",
                        "运费和发货时效以提交订单时页面显示为准，本店暂未在知识库里维护固定运费标准；如果页面没有显示，请先不要付款，联系店主确认。",
                        "运费,邮费,发货,快递,配送,多久", 2, t),
                row("demo-faq-03", "可以退货或换货吗？",
                        "退换货规则以订单页面和店主确认为准，本店暂未在知识库里维护固定的退换期限。收到书后如有破损或错发，请保留订单信息联系店主处理。",
                        "退货,换货,退款,破损,错发", 3, t),
                row("demo-faq-04", "怎么注册和登录？忘记密码怎么办？",
                        "点击首页的注册入口填写用户名、密码和联系方式即可注册，注册后用用户名和密码登录。当前版本还没有自助找回密码功能，忘记密码请联系店主重置。",
                        "注册,登录,账号,密码,忘记", 4, t),
                row("demo-faq-05", "怎么查看我的订单？",
                        "登录后进入「我的订单」即可查看自己提交过的订单和明细；未登录时看不到订单，请先登录再查看。",
                        "订单,我的订单,查看订单,订单状态", 5, t),
                row("demo-faq-06", "书的价格和库存准确吗？",
                        "价格以书目页面和提交订单时显示的为准。库存以书目页、购物车和知识库检索结果中显示的为准："
                                + "「库存 N」表示当前在售 N 本，「缺货」表示暂时无货，「库存未知」表示尚未维护库存数据；"
                                + "未维护库存的书如需要确认，下单前可联系店主。",
                        "价格,库存,有货,缺货,多少钱", 6, t),
                row("demo-faq-07", "能推荐几本书吗？",
                        "可以告诉 AI 助手你喜欢的作者、题材或书名关键词，它会先在本店书目里检索再推荐；只会推荐书目里真实存在的书，不会编造书名和价格。",
                        "推荐,荐书,好看,书单", 7, t),
                row("demo-faq-08", "可以试读吗？怎么试读？",
                        "进入图书详情页点「试读」/「目录与试读」，可免费试读全书试读章节总字数的前 10%，上限外章节目录可见、正文购买后解锁；没有维护试读章节的书详情页会如实显示暂无试读。",
                        "试读,试看,预览,免费看,前10%", 8, t)
        );
    }

    private static FaqEntity row(String id, String question, String answer,
                                 String keywords, int sortOrder, LocalDateTime t) {
        FaqEntity e = new FaqEntity();
        e.setId(id);
        e.setQuestion(question);
        e.setAnswer(answer);
        e.setKeywords(keywords);
        e.setSortOrder(sortOrder);
        e.setEnabled(true);
        e.setCreatedAt(t);
        e.setUpdatedAt(t);
        return e;
    }
}
