package ai;

/**
 * Minimal JSON writer for knowledge-base search results.
 * The project has no JSON library on the classpath and step 1 does
 * not justify adding one; this writer escapes strings correctly
 * (quotes, backslash, control characters) and nothing more.
 */
public class KbJson {

    private KbJson() {
    }

    public static String toJson(KbSearchResult result) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"query\":").append(quote(result.getQuery()));
        sb.append(",\"message\":").append(quote(result.getMessage()));
        sb.append(",\"books\":[");
        boolean first = true;
        for (KbSearchResult.BookHit book : result.getBooks()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            sb.append("{\"id\":").append(quote(book.getId()));
            sb.append(",\"name\":").append(quote(book.getName()));
            sb.append(",\"author\":").append(quote(book.getAuthor()));
            sb.append(",\"price\":").append(book.getPrice());
            sb.append(",\"stock\":");
            sb.append(book.getStock() == null ? "null" : book.getStock().toString());
            sb.append(",\"description\":").append(quote(book.getDescriptionSnippet()));
            sb.append(",\"score\":").append(book.getScore());
            sb.append('}');
        }
        sb.append("],\"faqs\":[");
        first = true;
        for (KbSearchResult.FaqHit faq : result.getFaqs()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            sb.append("{\"question\":").append(quote(faq.getQuestion()));
            sb.append(",\"answer\":").append(quote(faq.getAnswer()));
            sb.append(",\"score\":").append(faq.getScore());
            sb.append('}');
        }
        sb.append("]}");
        return sb.toString();
    }

    public static String errorJson(String message) {
        return "{\"error\":" + quote(message) + "}";
    }

    static String quote(String value) {
        if (value == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder(value.length() + 2);
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
        return sb.toString();
    }
}
