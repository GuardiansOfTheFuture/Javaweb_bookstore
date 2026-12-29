package com.bookstore.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 纯单元测试：自然语言查询的套话剥离、意图切分、同义词补词与派生词边界，不启动 Spring。 */
class KnowledgeSearchQueryTermsTest {

    @Test
    void derivesCoreWordsFromNaturalLanguageQuestions() {
        List<String> previewAsk = KnowledgeSearchService.deriveTerms("三体可以试读吗");
        assertTrue(previewAsk.contains("三体"), previewAsk::toString);
        assertTrue(previewAsk.contains("试读"), previewAsk::toString);
        assertEquals("三体可以试读吗", previewAsk.get(0), "原始切词必须排在最前并保留");

        assertTrue(KnowledgeSearchService.deriveTerms("可以试读吗").contains("试读"));
        assertTrue(KnowledgeSearchService.deriveTerms("有没有三体").contains("三体"));
        assertTrue(KnowledgeSearchService.deriveTerms("请问怎么退货").contains("退货"));
        assertTrue(KnowledgeSearchService.deriveTerms("刘慈欣的书多少钱").contains("刘慈欣"));
        assertTrue(KnowledgeSearchService.deriveTerms("刘慈欣多少钱").contains("刘慈欣"));
    }

    @Test
    void keepsOriginalTermsIncludingBoilerplateCharsAndNeverAddsSingleCharDerivedTerms() {
        List<String> pureFiller = KnowledgeSearchService.deriveTerms("可以吗");
        assertEquals(List.of("可以吗"), pureFiller, "纯套话只保留原始词，不产生空/单字派生词");

        for (String query : List.of("三体能试看吗", "书可以试读吗", "能吗", "啊呢呀")) {
            List<String> terms = KnowledgeSearchService.deriveTerms(query);
            assertTrue(terms.containsAll(KnowledgeSearchService.splitTerms(query)), "原始词始终保留");
            for (int i = KnowledgeSearchService.splitTerms(query).size(); i < terms.size(); i++) {
                assertTrue(terms.get(i).length() >= 2, "派生词不得为单字或空串：" + terms);
            }
        }
    }

    @Test
    void addsPreviewSynonymOnlyFromExplicitTriggers() {
        assertTrue(KnowledgeSearchService.deriveTerms("三体可以试看吗").contains("试读"));
        assertTrue(KnowledgeSearchService.deriveTerms("有没有预览").contains("试读"));
        assertTrue(KnowledgeSearchService.deriveTerms("哪里能免费看").contains("试读"));
    }

    @Test
    void splitsQuestionMarksExclamationAndFullWidthSpace() {
        assertEquals(List.of("三体", "试看"), KnowledgeSearchService.splitTerms("三体？ 三体！　试看"));
        assertEquals(List.of("三体"), KnowledgeSearchService.deriveTerms("三体？"));
        assertFalse(KnowledgeSearchService.deriveTerms("三体！").get(0).endsWith("！"));
    }

    @Test
    void capsTotalTermsByTruncatingDerivedPartOnly() {
        List<String> rawHeavy = new ArrayList<>();
        for (int i = 1; i <= 15; i++) {
            rawHeavy.add("原词" + i);
        }
        String overRawQuery = String.join(" ", rawHeavy) + " 三体可以试读吗";
        List<String> overRawTerms = KnowledgeSearchService.deriveTerms(overRawQuery);
        assertTrue(overRawTerms.containsAll(rawHeavy), "超过上限时原始词仍一个不删");
        assertEquals(rawHeavy.size() + 1, overRawTerms.size(), "只截断派生部分，原始词全部保留");

        List<String> capped = KnowledgeSearchService.deriveTerms(
                "试读退货换货运费发货库存价格推荐订单注册登录密码请问我真的想问问怎么退货");
        assertTrue(capped.size() <= KnowledgeSearchService.MAX_TOTAL_TERMS);
        assertEquals(capped.get(0), KnowledgeSearchService.splitTerms(
                "试读退货换货运费发货库存价格推荐订单注册登录密码请问我真的想问问怎么退货").get(0));
        assertEquals(capped.size(), capped.stream().distinct().count(), "去重且顺序稳定");
    }
}
