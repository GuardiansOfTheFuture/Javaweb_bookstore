package ai;

import java.util.List;

/**
 * Structured result of one knowledge-base search.
 *
 * This is the retrieval contract for the AI assistant (step 1 of the
 * AI chat + knowledge base feature): step 2 will feed these hits to a
 * large model as grounding context, so every fact the model may quote
 * (title, author, price, FAQ answer) must come from here, never from
 * the model's imagination.
 *
 * Note on stock: the current book table has no stock column, so
 * {@link BookHit#stock} is always null for now. It is part of the
 * contract already so the chat layer can honestly say "stock unknown"
 * instead of inventing a number; fill it once a stock column exists.
 */
public class KbSearchResult {

    private final String query;
    private final List<BookHit> books;
    private final List<FaqHit> faqs;
    private final String message;

    public KbSearchResult(String query, List<BookHit> books,
                          List<FaqHit> faqs, String message) {
        this.query = query;
        this.books = books;
        this.faqs = faqs;
        this.message = message;
    }

    public String getQuery() { return query; }
    public List<BookHit> getBooks() { return books; }
    public List<FaqHit> getFaqs() { return faqs; }
    /** Human-readable summary / empty-result fallback, never null. */
    public String getMessage() { return message; }
    public boolean isEmpty() { return books.isEmpty() && faqs.isEmpty(); }

    /** One matched book from the book table. */
    public static class BookHit {
        private final String id;
        private final String name;
        private final String author;
        private final double price;
        private final Integer stock; // null = unknown (no stock column yet)
        private final String descriptionSnippet;
        private final int score;

        public BookHit(String id, String name, String author, double price,
                       Integer stock, String descriptionSnippet, int score) {
            this.id = id;
            this.name = name;
            this.author = author;
            this.price = price;
            this.stock = stock;
            this.descriptionSnippet = descriptionSnippet;
            this.score = score;
        }

        public String getId() { return id; }
        public String getName() { return name; }
        public String getAuthor() { return author; }
        public double getPrice() { return price; }
        public Integer getStock() { return stock; }
        public String getDescriptionSnippet() { return descriptionSnippet; }
        public int getScore() { return score; }
    }

    /** One matched FAQ entry from the knowledge base. */
    public static class FaqHit {
        private final String question;
        private final String answer;
        private final int score;

        public FaqHit(String question, String answer, int score) {
            this.question = question;
            this.answer = answer;
            this.score = score;
        }

        public String getQuestion() { return question; }
        public String getAnswer() { return answer; }
        public int getScore() { return score; }
    }
}
