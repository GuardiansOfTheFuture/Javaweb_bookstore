package ai;

import java.util.ArrayList;
import java.util.List;

import dao.BookDao;
import domain.Book;

/**
 * Business-flow tests for the knowledge-base retrieval layer
 * (AI chat + knowledge base, step 1). Plain main-method assertions,
 * no test framework -- same style as tests/utils/PasswordHasherTest.
 * Run by CI; exits non-zero on the first failed check count > 0.
 */
public class KnowledgeSearchServiceTest {

    private static int checks = 0;
    private static int failures = 0;

    /** In-memory BookDao: substring match like the SQL LIKE version. */
    static class FakeBookDao implements BookDao {
        private final List<Book> books = new ArrayList<Book>();

        FakeBookDao() {
            books.add(book("1", "Java 编程思想", "Bruce Eckel", 108.0,
                "经典 Java 入门与进阶读物，讲解面向对象与并发。"));
            books.add(book("2", "深入理解计算机系统", "Randal Bryant", 139.0,
                "从程序员视角讲解计算机系统，含编译与链接。"));
            books.add(book("3", "Java 核心技术", "Cay Horstmann", 119.0,
                "Java 语言与类库的权威指南。"));
            books.add(book("4", "三体", "刘慈欣", 45.0,
                "地球文明与三体文明的信息交流、生存斗争。"));
        }

        private Book book(String id, String name, String author,
                          double price, String description) {
            Book b = new Book();
            b.setId(id);
            b.setName(name);
            b.setAuthor(author);
            b.setPrice(price);
            b.setDescription(description);
            return b;
        }

        public List<Book> searchByKeyword(String keyword, int limit) {
            List<Book> found = new ArrayList<Book>();
            for (Book b : books) {
                if (contains(b.getName(), keyword)
                        || contains(b.getAuthor(), keyword)
                        || contains(b.getDescription(), keyword)) {
                    found.add(b);
                    if (found.size() >= limit) {
                        break;
                    }
                }
            }
            return found;
        }

        private boolean contains(String text, String keyword) {
            return text != null && keyword != null
                && text.toLowerCase().contains(keyword.toLowerCase());
        }

        public void add(Book book) { throw new UnsupportedOperationException(); }
        public Book find(String id) { throw new UnsupportedOperationException(); }
        public List<Book> getPageData(int s, int p) {
            throw new UnsupportedOperationException();
        }
        public int getTotalRecord() { throw new UnsupportedOperationException(); }
        public List<Book> getPageData(int s, int p, String c) {
            throw new UnsupportedOperationException();
        }
        public int getTotalRecord(String c) {
            throw new UnsupportedOperationException();
        }
    }

    public static void main(String[] args) {
        KnowledgeSearchService service =
            new KnowledgeSearchService(new FakeBookDao());

        // 1. Hit by title keyword, ranked, structured fields present.
        KbSearchResult r = service.search("Java", 5);
        check(r.getBooks().size() == 2, "Java hits two books");
        check(r.getBooks().get(0).getName() != null
            && r.getBooks().get(0).getPrice() > 0, "book hit has name/price");
        check(r.getBooks().get(0).getStock() == null,
            "stock is null (no stock column, never invented)");
        check(!r.isEmpty() && r.getMessage().contains("2"),
            "message summarizes hits");

        // 2. Hit by author.
        r = service.search("刘慈欣", 5);
        check(r.getBooks().size() == 1
            && "三体".equals(r.getBooks().get(0).getName()),
            "author search finds the book");

        // 3. FAQ hit (shipping question), no book noise required.
        r = service.search("运费", 5);
        check(!r.getFaqs().isEmpty()
            && r.getFaqs().get(0).getAnswer().contains("运费"),
            "FAQ hit for shipping");

        // 4. Miss: empty result with human fallback, not an error.
        r = service.search("不存在的书xyz", 5);
        check(r.isEmpty(), "miss returns empty lists");
        check(r.getMessage().contains("没有找到"), "miss has fallback message");

        // 5. Empty / blank / null query rejected with human message.
        check(rejected(service, null), "null query rejected");
        check(rejected(service, ""), "empty query rejected");
        check(rejected(service, "   "), "blank query rejected");

        // 6. Over-long query rejected.
        StringBuilder longQuery = new StringBuilder();
        for (int i = 0; i < KnowledgeSearchService.MAX_QUERY_LENGTH + 1; i++) {
            longQuery.append('书');
        }
        check(rejected(service, longQuery.toString()), "over-long query rejected");

        // 7. Limit clamping: 0 -> default, huge -> max, 1 -> one book.
        check(service.search("Java", 1).getBooks().size() == 1,
            "limit=1 returns one book");
        check(service.search("Java", 0).getBooks().size() == 2,
            "limit=0 falls back to default");
        check(service.search("Java", 9999).getBooks().size() == 2,
            "huge limit clamped, still correct");

        // 8. Multi-term query merges and de-duplicates.
        r = service.search("Java 刘慈欣", 5);
        check(r.getBooks().size() == 3, "multi-term merge de-duplicates");

        // 9. JSON contract: fields present, quotes escaped.
        String json = KbJson.toJson(service.search("Java", 5));
        check(json.contains("\"books\":[") && json.contains("\"faqs\":[")
            && json.contains("\"stock\":null"), "JSON has contract fields");
        check(KbJson.errorJson("a\"b\\c").equals("{\"error\":\"a\\\"b\\\\c\"}"),
            "JSON escaping of quote/backslash");

        System.out.println("KnowledgeSearchServiceTest: "
            + checks + " checks, " + failures + " failures");
        if (failures > 0) {
            System.exit(1);
        }
    }

    private static boolean rejected(KnowledgeSearchService service, String q) {
        try {
            service.search(q, 5);
            return false;
        } catch (IllegalArgumentException e) {
            return e.getMessage() != null && !e.getMessage().isEmpty();
        }
    }

    private static void check(boolean condition, String label) {
        checks++;
        if (condition) {
            System.out.println("OK   " + label);
        } else {
            failures++;
            System.out.println("FAIL " + label);
        }
    }
}
