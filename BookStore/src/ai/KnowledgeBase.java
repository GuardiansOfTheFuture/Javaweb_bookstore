package ai;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Knowledge base content that does not live in the database (yet):
 * the store FAQ.
 *
 * Book facts are NOT duplicated here; they are read live from the
 * existing book table via dao.BookDao so price/description can never
 * drift from the catalog. The FAQ is seed data in code for now
 * because there is no FAQ table or admin UI yet -- this is the
 * smallest step that fits the current architecture. When FAQ editing
 * is needed, move these entries into a faq table behind the same
 * {@link #searchFaqs(String, int)} contract.
 *
 * Answers deliberately avoid inventing facts the store does not
 * define (exact shipping fees, return windows, ...): they point to
 * the checkout / order pages where the real value is shown. The AI
 * chat layer (step 2) must keep that honesty.
 */
public class KnowledgeBase {

    public static class FaqEntry {
        private final String question;
        private final String answer;
        private final String[] keywords;

        FaqEntry(String question, String answer, String... keywords) {
            this.question = question;
            this.answer = answer;
            this.keywords = keywords;
        }

        public String getQuestion() { return question; }
        public String getAnswer() { return answer; }
        public String[] getKeywords() { return keywords; }
    }

    private static final List<FaqEntry> FAQ = new ArrayList<FaqEntry>();

    static {
        FAQ.add(new FaqEntry(
            "\u600e\u4e48\u4e70\u4e66\uff1f\u4e0b\u5355\u6d41\u7a0b\u662f\u4ec0\u4e48\uff1f",
            "\u5148\u6ce8\u518c\u5e76\u767b\u5f55\u8d26\u53f7\uff0c\u5728\u9996\u9875\u6216\u5206\u7c7b\u91cc\u627e\u5230\u60f3\u4e70\u7684\u4e66\uff0c\u52a0\u5165\u8d2d\u7269\u8f66\u540e\u5230\u8d2d\u7269\u8f66\u9875\u9762\u786e\u8ba4\u6570\u91cf\uff0c\u518d\u63d0\u4ea4\u8ba2\u5355\u5373\u53ef\u3002\u63d0\u4ea4\u540e\u53ef\u4ee5\u5728\u300c\u6211\u7684\u8ba2\u5355\u300d\u91cc\u67e5\u770b\u8ba2\u5355\u72b6\u6001\u3002",
            "\u4e70\u4e66", "\u4e0b\u5355", "\u8d2d\u4e70", "\u8d2d\u7269\u8f66", "\u6d41\u7a0b", "\u600e\u4e48\u4e70"));
        FAQ.add(new FaqEntry(
            "\u8fd0\u8d39\u600e\u4e48\u7b97\uff1f\u591a\u4e45\u53d1\u8d27\uff1f",
            "\u8fd0\u8d39\u548c\u53d1\u8d27\u65f6\u6548\u4ee5\u63d0\u4ea4\u8ba2\u5355\u65f6\u9875\u9762\u663e\u793a\u4e3a\u51c6\uff0c\u672c\u5e97\u6682\u672a\u5728\u77e5\u8bc6\u5e93\u91cc\u7ef4\u62a4\u56fa\u5b9a\u8fd0\u8d39\u6807\u51c6\uff1b\u5982\u679c\u9875\u9762\u6ca1\u6709\u663e\u793a\uff0c\u8bf7\u5148\u4e0d\u8981\u4ed8\u6b3e\uff0c\u8054\u7cfb\u5e97\u4e3b\u786e\u8ba4\u3002",
            "\u8fd0\u8d39", "\u90ae\u8d39", "\u53d1\u8d27", "\u5feb\u9012", "\u914d\u9001", "\u591a\u4e45"));
        FAQ.add(new FaqEntry(
            "\u53ef\u4ee5\u9000\u8d27\u6216\u6362\u8d27\u5417\uff1f",
            "\u9000\u6362\u8d27\u89c4\u5219\u4ee5\u8ba2\u5355\u9875\u9762\u548c\u5e97\u4e3b\u786e\u8ba4\u4e3a\u51c6\uff0c\u672c\u5e97\u6682\u672a\u5728\u77e5\u8bc6\u5e93\u91cc\u7ef4\u62a4\u56fa\u5b9a\u7684\u9000\u6362\u671f\u9650\u3002\u6536\u5230\u4e66\u540e\u5982\u6709\u7834\u635f\u6216\u9519\u53d1\uff0c\u8bf7\u4fdd\u7559\u8ba2\u5355\u4fe1\u606f\u8054\u7cfb\u5e97\u4e3b\u5904\u7406\u3002",
            "\u9000\u8d27", "\u6362\u8d27", "\u9000\u6b3e", "\u7834\u635f", "\u9519\u53d1"));
        FAQ.add(new FaqEntry(
            "\u600e\u4e48\u6ce8\u518c\u548c\u767b\u5f55\uff1f\u5fd8\u8bb0\u5bc6\u7801\u600e\u4e48\u529e\uff1f",
            "\u70b9\u51fb\u9996\u9875\u7684\u6ce8\u518c\u5165\u53e3\u586b\u5199\u7528\u6237\u540d\u3001\u5bc6\u7801\u548c\u8054\u7cfb\u65b9\u5f0f\u5373\u53ef\u6ce8\u518c\uff0c\u6ce8\u518c\u540e\u7528\u7528\u6237\u540d\u548c\u5bc6\u7801\u767b\u5f55\u3002\u5f53\u524d\u7248\u672c\u8fd8\u6ca1\u6709\u81ea\u52a9\u627e\u56de\u5bc6\u7801\u529f\u80fd\uff0c\u5fd8\u8bb0\u5bc6\u7801\u8bf7\u8054\u7cfb\u5e97\u4e3b\u91cd\u7f6e\u3002",
            "\u6ce8\u518c", "\u767b\u5f55", "\u8d26\u53f7", "\u5bc6\u7801", "\u5fd8\u8bb0"));
        FAQ.add(new FaqEntry(
            "\u600e\u4e48\u67e5\u770b\u6211\u7684\u8ba2\u5355\uff1f",
            "\u767b\u5f55\u540e\u8fdb\u5165\u300c\u6211\u7684\u8ba2\u5355\u300d\u5373\u53ef\u67e5\u770b\u81ea\u5df1\u63d0\u4ea4\u8fc7\u7684\u8ba2\u5355\u548c\u660e\u7ec6\uff1b\u672a\u767b\u5f55\u65f6\u770b\u4e0d\u5230\u8ba2\u5355\uff0c\u8bf7\u5148\u767b\u5f55\u518d\u67e5\u770b\u3002",
            "\u8ba2\u5355", "\u6211\u7684\u8ba2\u5355", "\u67e5\u770b\u8ba2\u5355", "\u8ba2\u5355\u72b6\u6001"));
        FAQ.add(new FaqEntry(
            "\u4e66\u7684\u4ef7\u683c\u548c\u5e93\u5b58\u51c6\u786e\u5417\uff1f",
            "\u4ef7\u683c\u4ee5\u4e66\u76ee\u9875\u9762\u548c\u63d0\u4ea4\u8ba2\u5355\u65f6\u663e\u793a\u7684\u4e3a\u51c6\u3002\u5f53\u524d\u7cfb\u7edf\u8fd8\u6ca1\u6709\u7ef4\u62a4\u5e93\u5b58\u6570\u91cf\uff0cAI \u52a9\u624b\u65e0\u6cd5\u786e\u8ba4\u67d0\u672c\u4e66\u8fd8\u6709\u6ca1\u6709\u8d27\uff1b\u4e0b\u5355\u524d\u5982\u9700\u786e\u8ba4\u5e93\u5b58\uff0c\u8bf7\u8054\u7cfb\u5e97\u4e3b\u3002",
            "\u4ef7\u683c", "\u5e93\u5b58", "\u6709\u8d27", "\u7f3a\u8d27", "\u591a\u5c11\u94b1"));
        FAQ.add(new FaqEntry(
            "\u80fd\u63a8\u8350\u51e0\u672c\u4e66\u5417\uff1f",
            "\u53ef\u4ee5\u544a\u8bc9 AI \u52a9\u624b\u4f60\u559c\u6b22\u7684\u4f5c\u8005\u3001\u9898\u6750\u6216\u4e66\u540d\u5173\u952e\u8bcd\uff0c\u5b83\u4f1a\u5148\u5728\u672c\u5e97\u4e66\u76ee\u91cc\u68c0\u7d22\u518d\u63a8\u8350\uff1b\u53ea\u4f1a\u63a8\u8350\u4e66\u76ee\u91cc\u771f\u5b9e\u5b58\u5728\u7684\u4e66\uff0c\u4e0d\u4f1a\u7f16\u9020\u4e66\u540d\u548c\u4ef7\u683c\u3002",
            "\u63a8\u8350", "\u8350\u4e66", "\u597d\u770b", "\u4e66\u5355"));
    }

    /** All FAQ entries (read-only), for tests and future admin tooling. */
    public List<FaqEntry> allFaqs() {
        return Collections.unmodifiableList(FAQ);
    }

    /**
     * Rank FAQ entries against the query terms. A term hits when it
     * appears in the question, the answer, or the keyword list;
     * keyword/question hits weigh more than answer hits.
     */
    public List<KbSearchResult.FaqHit> searchFaqs(List<String> terms, int limit) {
        List<KbSearchResult.FaqHit> hits = new ArrayList<KbSearchResult.FaqHit>();
        for (FaqEntry entry : FAQ) {
            int score = 0;
            for (String term : terms) {
                if (term.isEmpty()) {
                    continue;
                }
                for (String keyword : entry.keywords) {
                    if (keyword.contains(term) || term.contains(keyword)) {
                        score += 3;
                        break;
                    }
                }
                if (entry.question.contains(term)) {
                    score += 2;
                } else if (entry.answer.contains(term)) {
                    score += 1;
                }
            }
            if (score > 0) {
                hits.add(new KbSearchResult.FaqHit(entry.question, entry.answer, score));
            }
        }
        Collections.sort(hits, new Comparator<KbSearchResult.FaqHit>() {
            public int compare(KbSearchResult.FaqHit a, KbSearchResult.FaqHit b) {
                return b.getScore() - a.getScore();
            }
        });
        if (hits.size() > limit) {
            return new ArrayList<KbSearchResult.FaqHit>(hits.subList(0, limit));
        }
        return hits;
    }
}
